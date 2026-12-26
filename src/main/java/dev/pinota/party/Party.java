package dev.pinota.party;

import dev.pinota.Messages;
import dev.pinota.PinotaPlugin;
import dev.pinota.Settings;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.time.ZonedDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.stream.Collectors;

/**
 * Parties, one after the other. Everything is on the global thread, except for what a pinata does and where it can be asked
 * from everywhere.
 */
public final class Party {

    /** @param now whether an admin wants it, no matter how many players there are */
    private record Request(@Nullable PinataType type, @Nullable Places.Place place, boolean now) {
    }

    /** One pinata of a party that is about to start. */
    private record Spot(PinataType type, Places.Place place) {
    }

    private static final String WAITING = "waiting parties";
    private static final int TRIES = 8;
    private static final long PAUSE_MILLIS = 5000;

    private final PinotaPlugin plugin;
    private final Hidden hidden;
    private final Map<UUID, Pinata> pinatas = new ConcurrentHashMap<>();
    private final Deque<Request> waiting = new ArrayDeque<>();
    /** A new one each time, because the server never takes someone who leaves off a bar. */
    private @Nullable BossBar countdownBar;
    private @Nullable ScheduledTask countdown;
    private volatile boolean on;
    /** Where this party is. */
    private volatile Set<String> worlds = Set.of();
    private volatile @Nullable ZonedDateTime next;
    /** Pinatas of this party that are still to come or out there. */
    private int left;
    /** Changes with every party, so a pinata that comes too late is not part of the next one. */
    private int number;
    private long pauseUntil;
    private boolean told;

    public Party(PinotaPlugin plugin, Hidden hidden) {
        this.plugin = plugin;
        this.hidden = hidden;
    }

    /** Parties that the last run of the server owes the players start now. */
    public void begin() {
        for (int i = plugin.votes().remembered(WAITING); i > 0; i--) waiting.add(new Request(null, null, false));
        planNext();
        Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, task -> everySecond(), 20, 20);
    }

    /** After a reload the times can be others. */
    public void planNext() {
        next = plugin.settings().schedule.next(now());
    }

    private ZonedDateTime now() {
        return ZonedDateTime.now(plugin.settings().timeZone);
    }

    private void everySecond() {
        hidden.keep();
        ZonedDateTime planned = next;
        if (planned != null && !now().isBefore(planned)) {
            planNext();
            start(null, null);
        }
        tryNext();
    }

    /** One more party, after those that are waiting already. Null for a random pinata and a random place. */
    public void start(@Nullable PinataType type, @Nullable Places.Place place) {
        waiting.add(new Request(type, place, false));
        remember();
        tryNext();
    }

    /** What an admin starts comes first. */
    public void startNow(@Nullable PinataType type, @Nullable Places.Place place) {
        waiting.addFirst(new Request(type, place, true));
        remember();
        tryNext();
    }

    /** Until a party is over it counts as waiting, so a crash in the middle of it does not take it away. */
    private void remember() {
        plugin.votes().remember(WAITING, waiting.size() + (on ? 1 : 0));
    }

    private void tryNext() {
        Request request = waiting.peek();
        if (on || request == null || plugin.isHeld() || System.currentTimeMillis() < pauseUntil) return;
        Settings settings = plugin.settings();
        if (!request.now && Bukkit.getOnlinePlayers().size() < settings.minPlayers) {
            if (!told) plugin.messages().send(Messages.everyone(), "party.waiting", "players", settings.minPlayers);
            told = true;
            return;
        }
        told = false;
        waiting.poll();
        List<Spot> spots = choose(request, settings);
        if (spots.isEmpty()) {
            plugin.getLogger().warning("There is no pinata in pinatas.yml, so there is no party.");
            remember();
            return;
        }
        on = true;
        number++;
        left = spots.size();
        worlds = spots.stream().map(spot -> spot.place.world()).collect(Collectors.toUnmodifiableSet());
        remember();
        hidden.worlds(worlds);
        countDown(spots, settings.countdown);
    }

    private List<Spot> choose(Request request, Settings settings) {
        List<Spot> spots = new ArrayList<>();
        for (int i = 0; i < settings.pinatas; i++) {
            PinataType type = request.type != null ? request.type : settings.anyType();
            if (type != null) spots.add(new Spot(type, request.place != null && request.place.middle() != null ? request.place : plugin.places().any()));
        }
        return spots;
    }

    /** Those who hear about this party. */
    Audience audience() {
        if (!plugin.settings().onlyWorld) return Messages.everyone();
        List<Audience> there = new ArrayList<>(Bukkit.getOnlinePlayers().stream().filter(player -> worlds.contains(player.getWorld().getName())).toList());
        there.add(Bukkit.getConsoleSender());
        return Audience.audience(there);
    }

    /** Whether a player sees the bars. */
    boolean seesBar(Player player) {
        return switch (plugin.settings().bar) {
            case EVERYONE -> true;
            case WORLD -> worlds.contains(player.getWorld().getName());
            case OFF -> false;
        };
    }

    private void countDown(List<Spot> spots, int seconds) {
        int party = number;
        if (seconds <= 0) {
            spots.forEach(spot -> appear(spot, TRIES, party));
            return;
        }
        Settings settings = plugin.settings();
        BossBar bar = BossBar.bossBar(Component.empty(), 1, settings.barColor == null ? BossBar.Color.PINK : settings.barColor, settings.barStyle);
        countdownBar = bar;
        int[] at = {seconds};
        countdown = Bukkit.getGlobalRegionScheduler().runAtFixedRate(plugin, task -> {
            if (at[0] == 0) {
                task.cancel();
                countdown = null;
                hideCountdown();
                spots.forEach(spot -> appear(spot, TRIES, party));
                return;
            }
            bar.name(plugin.messages().component("party.countdown-bar", "seconds", at[0]));
            bar.progress((float) at[0] / seconds);
            Bukkit.getOnlinePlayers().stream().filter(this::seesBar).forEach(player -> player.showBossBar(bar));
            if (at[0] == seconds || at[0] <= 5) plugin.messages().send(audience(), "party.countdown", "seconds", at[0]);
            at[0]--;
        }, 1, 20);
    }

    private void hideCountdown() {
        BossBar bar = countdownBar;
        if (bar == null) return;
        countdownBar = null;
        Bukkit.getOnlinePlayers().forEach(player -> player.hideBossBar(bar));
    }

    /** The server keeps someone who left as long as there is a bar for them. */
    void quit(Player player) {
        pinatas.values().forEach(pinata -> pinata.quit(player));
    }

    /** Looks for room at a place. If there is none, the pinata appears right in the middle. */
    private void appear(Spot spot, int tries, int party) {
        PinataType type = spot.type;
        Places.Place place = spot.place;
        Location at = tries == 0 ? place.middle() : place.random();
        if (at == null) { // its world was unloaded during the countdown
            gone(party);
            return;
        }
        at.getWorld().getChunkAtAsync(at).whenComplete((chunk, problem) -> Bukkit.getRegionScheduler().execute(plugin, at, () -> {
            Location room = null;
            Pinata pinata = null;
            try {
                room = place.inAir() ? (Places.isFree(at.getBlock()) ? at : null) : place.ground(at);
                if (room != null || tries == 0) pinata = Pinata.appear(plugin, type, room == null ? at : room);
            } catch (RuntimeException e) { // another plugin can fail when a mob appears, and the party must not hang then
                plugin.getLogger().log(Level.SEVERE, "A pinata could not appear at " + place.name(), e);
            }
            boolean again = room == null && tries > 0;
            Pinata made = pinata;
            Bukkit.getGlobalRegionScheduler().execute(plugin, () -> {
                if (again) {
                    appear(spot, tries - 1, party);
                    return;
                }
                if (made == null) {
                    plugin.getLogger().warning("The server does not let a " + type.mob().getKey().getKey() + " appear at " + place.name()
                            + ". Monsters need a difficulty other than peaceful.");
                    gone(party);
                } else if (party != number || !on) { // stopped in the meantime
                    made.removeSoon();
                } else {
                    pinatas.put(made.id(), made);
                    plugin.messages().send(audience(), "party.spawn", describe(made));
                }
            });
        }));
    }

    private static Object[] describe(Pinata pinata) {
        Location spot = pinata.seen();
        return new Object[]{"pinata", pinata.name(), "hits", pinata.left(), "x", spot.getBlockX(), "y", spot.getBlockY(), "z", spot.getBlockZ(),
                "world", spot.getWorld().getName()};
    }

    /** What is going on right now, for one player or admin. */
    public void tell(Audience to) {
        if (on && pinatas.isEmpty()) plugin.messages().send(to, "info.countdown");
        for (Pinata pinata : pinatas.values()) plugin.messages().send(to, "info.running", describe(pinata));
        int more = plugin.votes().remembered(WAITING) - (on ? 1 : 0);
        if (more > 0) plugin.messages().send(to, "info.waiting", "count", more);
    }

    /** A pinata is broken or got away. Called from its thread. */
    void ended(Pinata pinata) {
        Bukkit.getGlobalRegionScheduler().execute(plugin, () -> {
            if (pinatas.remove(pinata.id()) != null) gone(number);
        });
    }

    private void gone(int party) {
        if (party != number || !on || --left > 0) return;
        over();
    }

    private void over() {
        on = false;
        pauseUntil = System.currentTimeMillis() + PAUSE_MILLIS;
        remember();
        worlds = Set.of();
        hidden.worlds(worlds);
    }

    /**
     * Ends everything, and those that were waiting too.
     *
     * @return false if there was nothing
     */
    public boolean stop() {
        boolean any = on || !waiting.isEmpty();
        waiting.clear();
        if (countdown != null) countdown.cancel();
        countdown = null;
        hideCountdown();
        List.copyOf(pinatas.values()).forEach(Pinata::removeSoon);
        pinatas.clear();
        over();
        pauseUntil = 0;
        return any;
    }

    /** When the plugin stops. The party is still owed then. */
    public void end() {
        hideCountdown();
        for (Pinata pinata : pinatas.values()) {
            if (Bukkit.isStopping()) pinata.cleanUp(); // the world does not save the mob, and Folia cannot remove it any more
            else if (Bukkit.isOwnedByCurrentRegion(pinata.seen())) pinata.remove();
        }
        pinatas.clear();
    }

    /** The pinata that an entity is, or null. */
    @Nullable Pinata find(UUID entity) {
        return pinatas.get(entity);
    }

    public boolean isOn() {
        return on;
    }

    /** Where a pinata is right now, or null if there is none. */
    public @Nullable Location spot() {
        Collection<Pinata> out = pinatas.values();
        return out.isEmpty() ? null : out.iterator().next().seen();
    }

    /** When the next party of the schedule starts, or null. */
    public @Nullable ZonedDateTime next() {
        return next;
    }
}
