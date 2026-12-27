package dev.pinota;

import dev.pinota.party.PinataType;
import dev.pinota.party.Schedule;
import dev.pinota.reward.Rewards;
import net.kyori.adventure.bossbar.BossBar;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/** The settings of config.yml together with the pinatas of pinatas.yml. A reload makes a new one. */
public final class Settings {

    public enum Bar {EVERYONE, WORLD, OFF}

    private enum Announce {EVERYONE, WORLD}

    private static final int MOST_PINATAS = 50;

    public final int goal;
    public final Schedule schedule;
    public final ZoneId timeZone;
    public final int minPlayers;
    public final int countdown;
    public final int pinatas;
    /** The names of the places that random parties use, or none for all. */
    public final List<String> places;
    /** Whether only those in the world of a party hear about it. */
    public final boolean onlyWorld;
    public final Bar bar;
    /** Null for a rainbow. */
    public final @Nullable BossBar.Color barColor;
    public final BossBar.Overlay barStyle;
    /** Ticks between two steps of everything that changes its colours. 0 for never. */
    public final int animation;
    public final boolean mayHide;
    /** The only world where players can be hidden, or empty for all. */
    public final String hideOnlyIn;
    public final double hitCooldown;
    public final Set<Material> hitItems;
    public final double votedWithin;
    public final boolean listen;
    public final boolean keepOffline;
    public final int maxWaiting;
    public final int sayAfter;
    public final int backups;
    /** Where to vote. */
    public final List<String> links;
    /** Minutes between two reminders to vote. 0 for none. */
    public final int remindEvery;
    /** Hours after a vote until a player is reminded again. */
    public final double remindAfter;
    public final @Nullable Particle voteParticles;
    public final Rewards voteRewards;
    public final Map<Integer, Rewards> milestones;
    /** Whether servers and players are counted for the website. */
    public final boolean stats;
    private final Map<String, PinataType> types = new LinkedHashMap<>();

    /** @param problems gets a line for everything that is wrong */
    Settings(YamlConfiguration config, YamlConfiguration pinataFile, List<String> problems) {
        YamlConfiguration bundled = PinotaPlugin.bundled("config.yml");
        Reader file = new Reader(config, "config.yml: ", problems);
        file.onlyKnows(bundled);
        for (String key : bundled.getKeys(false)) {
            Reader below = file.below(key);
            if (below != null) below.onlyKnows(bundled.getConfigurationSection(key));
            else if (bundled.isConfigurationSection(key) && config.get(key) != null) file.problem(key, "its settings go on lines of their own below it");
        }

        goal = file.wholeOrStandard("party.votes", 20, 0);
        minPlayers = file.wholeOrStandard("party.min-players", 1, 0);
        countdown = file.wholeOrStandard("party.countdown", 10, 0);
        pinatas = file.whole("party.pinatas", 1, 1, MOST_PINATAS);
        timeZone = readZone(file);
        schedule = Schedule.read(file.texts("party.schedule"), problems);
        places = file.texts("party.places").stream().map(name -> name.toLowerCase(Locale.ROOT)).toList();
        onlyWorld = file.choice("party.announce", Announce.EVERYONE) == Announce.WORLD;
        // YAML reads a bare off as false
        bar = file.text("party.bar", "").equals("false") ? Bar.OFF : file.choice("party.bar", Bar.EVERYONE);
        List<String> colors = new ArrayList<>(BossBar.Color.NAMES.keys());
        colors.addFirst("rainbow");
        barColor = BossBar.Color.NAMES.value(file.choice("party.bar-color", "rainbow", colors));
        barStyle = BossBar.Overlay.NAMES.valueOr(file.choice("party.bar-style", "notched_20", BossBar.Overlay.NAMES.keys()), BossBar.Overlay.NOTCHED_20);
        animation = file.whole("party.animation", 10, 0);
        mayHide = file.flag("visibility.enabled", true);
        hideOnlyIn = file.text("visibility.world", "");
        hitCooldown = file.number("hit.cooldown", 0.5, 0, 3600);
        votedWithin = file.number("hit.voted-within", 0, 0, Integer.MAX_VALUE);
        hitItems = Set.copyOf(file.items("hit.items"));
        listen = file.flag("votes.listen", true);
        keepOffline = file.flag("votes.offline", true);
        maxWaiting = file.whole("votes.max-waiting", 0, 0);
        sayAfter = file.whole("votes.say-after", 2, 0);
        backups = file.whole("votes.backups", 7, 0);
        links = file.texts("votes.links").stream().filter(link -> isLink(file, link)).toList();
        remindEvery = file.wholeOrStandard("votes.remind-every", 0, 0);
        remindAfter = file.number("votes.remind-after", 24, 0, Integer.MAX_VALUE);
        voteParticles = file.particle("votes.particles", file.text("votes.particles", "happy_villager"));
        voteRewards = Rewards.read(file, "votes.rewards");
        milestones = Rewards.readNumbered(file, "votes.milestones");
        stats = file.flag("stats", true);
        readTypes(pinataFile, problems);
    }

    private void readTypes(YamlConfiguration pinataFile, List<String> problems) {
        ConfigurationSection known = PinotaPlugin.bundled("pinatas.yml").getConfigurationSection("llama");
        Reader file = new Reader(pinataFile, "pinatas.yml: ", problems);
        for (String name : file.keys()) {
            Reader pinata = file.below(name);
            if (pinata == null) {
                file.problem(name, "there is nothing in it. It needs at least a mob");
                continue;
            }
            PinataType type = PinataType.read(name.toLowerCase(Locale.ROOT), pinata, known);
            if (type == null) continue;
            if (types.putIfAbsent(type.id(), type) != null) file.problem(name, "there is another one with this name, and only the first is used");
        }
        if (types.isEmpty()) problems.add("pinatas.yml: there is no pinata in it, so no party can start");
    }

    /** The game cannot send one that is not valid. */
    private static boolean isLink(Reader file, String text) {
        try {
            URI link = new URI(text);
            if (link.getHost() != null && link.getScheme().matches("(?i)https?")) return true;
        } catch (URISyntaxException e) {
            // it is named below
        }
        file.problem("votes.links", "'" + text + "' is not a link. One is https://example.com/vote");
        return false;
    }

    private static ZoneId readZone(Reader file) {
        String name = file.text("party.time-zone", "auto");
        try {
            return name.equalsIgnoreCase("auto") ? ZoneId.systemDefault() : ZoneId.of(name);
        } catch (DateTimeException e) {
            file.problem("party.time-zone", "'" + name + "' is not a time zone. One is Europe/Berlin");
            return ZoneId.systemDefault();
        }
    }

    public @Nullable PinataType type(String id) {
        return types.get(id.toLowerCase(Locale.ROOT));
    }

    public List<String> typeNames() {
        return List.copyOf(types.keySet());
    }

    /** One of all pinatas, or null if there is none. */
    public @Nullable PinataType anyType() {
        double sum = types.values().stream().mapToDouble(PinataType::weight).sum();
        double at = sum <= 0 ? 0 : ThreadLocalRandom.current().nextDouble(sum);
        for (PinataType type : types.values()) {
            at -= type.weight();
            if (at < 0) return type;
        }
        return types.isEmpty() ? null : types.values().iterator().next();
    }
}
