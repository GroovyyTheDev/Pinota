package dev.pinota.votes;

import dev.pinota.Messages;
import dev.pinota.PinotaPlugin;
import dev.pinota.Settings;
import dev.pinota.reward.Rewards;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.regex.Pattern;

/** Counts votes, pays for them and tells the party about them. Votes come in on the global thread. */
public final class Votes {

    /** Votes that a player is about to be paid for. */
    private static final class Debt {
        final Player player;
        List<Voter.Waiting> votes = List.of();
        int total;

        Debt(Player player) {
            this.player = player;
        }
    }

    /** Sites send whatever someone typed there, and it ends up in commands of the console. The rest is for Bedrock names. */
    private static final Pattern NAME = Pattern.compile("[.*!+~-]?[A-Za-z0-9_]{1,20}");
    private static final String COUNTER = "party";
    private static final long SAME_VOTE_MILLIS = 600_000;
    private static final long TOP_MILLIS = 5000;
    private static final int MOST_TOP = 100;

    private final PinotaPlugin plugin;
    private final Store store;
    private final Map<String, Voter> voters;
    /** Counts that are still there after a restart. */
    private final Map<String, Integer> numbers;
    /** Votes that the chat does not know about yet, by player. */
    private final Map<String, Integer> unsaid = new HashMap<>();
    /** Those of them who made a party start. */
    private final Set<String> starters = new HashSet<>();
    /** Taken off the lists of those who wait, but not paid yet. */
    private final Set<Debt> debts = ConcurrentHashMap.newKeySet();
    private final Map<String, Long> stamps = new HashMap<>();
    private volatile int counter;
    private volatile List<Voter> top = List.of();
    private volatile long topUntil;

    public Votes(PinotaPlugin plugin) throws SQLException {
        this.plugin = plugin;
        store = new Store(plugin.getDataPath().resolve("votes.db"), plugin.getLogger());
        voters = new ConcurrentHashMap<>(store.voters());
        numbers = new ConcurrentHashMap<>(store.numbers());
        counter = remembered(COUNTER);
        if (voters.isEmpty() && Files.isDirectory(backups())) {
            plugin.getLogger().warning("There are no votes in votes.db, but there are copies of it in the folder backups. The documentation says how to go back to one.");
        }
    }

    private Path backups() {
        return plugin.getDataPath().resolve("backups");
    }

    public YearMonth month() {
        return YearMonth.now(plugin.settings().timeZone);
    }

    /**
     * One vote of a player, online or not.
     *
     * @param stamp the time the site wrote on it. If the same one comes again soon, the site has sent the vote twice
     */
    public void vote(String name, String site, String stamp) {
        if (!NAME.matcher(name).matches()) {
            plugin.getLogger().warning("A vote has a name that no player can have, so it does not count: "
                    + name.substring(0, Math.min(name.length(), 40)).replaceAll("[^ -~]", "?"));
            return;
        }
        String cleanSite = site.replaceAll("[^A-Za-z0-9._-]", "");
        long time = System.currentTimeMillis();
        if (!stamp.isBlank()) {
            stamps.values().removeIf(old -> time - old > SAME_VOTE_MILLIS);
            if (stamps.putIfAbsent(Store.id(name) + " " + cleanSite + " " + stamp, time) != null) return;
        }

        Settings settings = plugin.settings();
        Player online = Bukkit.getPlayerExact(name);
        String written = online == null ? name : online.getName();
        boolean held = plugin.isHeld(); // nobody knows the rewards before the files can be read
        Voter voter = voters.compute(Store.id(name), (id, old) -> {
            Voter now = (old == null ? Voter.unknown(written) : old).vote(written, month(), time);
            boolean waits = held || online == null && settings.keepOffline && (settings.maxWaiting == 0 || now.waiting().size() < settings.maxWaiting);
            return save(waits ? now.waitFor(new Voter.Waiting(cleanSite, now.total())) : now);
        });

        if (settings.goal > 0) setCounter(counter + 1);
        if (startParties()) starters.add(written);
        if (online != null && !held) {
            plugin.messages().send(online, "vote.thanks", "player", written, "site", cleanSite);
            Particle particles = settings.voteParticles;
            if (particles != null) {
                online.getScheduler().execute(plugin, () ->
                        online.getWorld().spawnParticle(particles, online.getLocation().add(0, 1, 0), 40, 0.5, 0.9, 0.5, 0.05), null, 1);
            }
            pay(online, cleanSite, false, voter.total());
        }
        if (unsaid.merge(written, 1, Integer::sum) > 1) return;
        if (settings.sayAfter == 0) say(written);
        else Bukkit.getGlobalRegionScheduler().runDelayed(plugin, task -> say(written), settings.sayAfter * 20L);
    }

    /**
     * Starts the parties that there are enough votes for.
     *
     * @return whether there was one
     */
    public boolean startParties() {
        int goal = plugin.settings().goal;
        int votes = counter;
        if (goal == 0 || votes < goal || plugin.isHeld()) return false;
        setCounter(votes % goal);
        for (int i = votes / goal; i > 0; i--) plugin.party().start(null, null);
        return true;
    }

    private void say(String name) {
        int count = unsaid.remove(name);
        int goal = plugin.settings().goal;
        boolean started = starters.remove(name);
        plugin.messages().send(Messages.everyone(), count == 1 ? "vote.one" : "vote.several", "player", name, "count", count, "progress",
                goal == 0 ? "" : started ? plugin.messages().component("vote.party")
                        : plugin.messages().component("vote.progress", "votes", counter, "goal", goal));
    }

    private void pay(Player player, String site, boolean wasOffline, int number) {
        Object[] values = {"player", player.getName(), "votes", number, "site", site};
        plugin.settings().voteRewards.give(plugin, player, site, wasOffline, values);
        Rewards milestone = plugin.settings().milestones.get(number);
        if (milestone == null) return;
        plugin.messages().send(Messages.everyone(), "vote.milestone", values);
        milestone.give(plugin, player, site, wasOffline, values);
    }

    /**
     * Gives a player what they voted for while they were away. First it is written down that the votes are paid, and only
     * then they are: as long as that is not possible, a restart would bring them back, and they would be paid again.
     */
    public void payWaiting(Player player) {
        if (plugin.isHeld()) return;
        Debt debt = new Debt(player);
        take(player.getName(), voter -> {
            debt.votes = voter.waiting();
            debt.total = voter.total();
            debts.add(debt);
        }, () -> {
            // it says no if they have left
            if (plugin.isEnabled() && !player.getScheduler().execute(plugin, () -> pay(debt), () -> giveBack(debt), 1)) giveBack(debt);
        });
    }

    /** Within the change of a voter, so what is saved last is the last change. */
    private Voter save(Voter voter) {
        store.save(voter);
        return voter;
    }

    private void pay(Debt debt) {
        if (!debts.remove(debt)) return;
        plugin.messages().send(debt.player, "vote.back", "count", debt.votes.size());
        int number = debt.total - debt.votes.size();
        for (Voter.Waiting vote : debt.votes) {
            number++;
            pay(debt.player, vote.site(), true, vote.number() == 0 ? number : vote.number());
        }
    }

    /** They left before they got it. */
    private void giveBack(Debt debt) {
        if (!debts.remove(debt)) return;
        voters.computeIfPresent(Store.id(debt.player.getName()), (id, voter) -> {
            List<Voter.Waiting> all = new ArrayList<>(debt.votes);
            all.addAll(voter.waiting());
            return save(voter.withWaiting(all));
        });
        // they can be back already
        Player player = plugin.isEnabled() ? Bukkit.getPlayer(debt.player.getUniqueId()) : null;
        if (player != null && player != debt.player) player.getScheduler().execute(plugin, () -> payWaiting(player), null, 1);
    }

    /** @return how many votes were waiting */
    public int clearWaiting(String name) {
        int[] count = {0};
        take(name, voter -> count[0] = voter.waiting().size(), () -> { });
        return count[0];
    }

    /**
     * Takes the votes that wait off the list of a player.
     *
     * @param before gets the player as they were, and is not called if nothing waits
     * @param after  runs once it is saved
     */
    private void take(String name, Consumer<Voter> before, Runnable after) {
        Voter old = find(name);
        if (old == null || old.waiting().isEmpty()) return;
        voters.computeIfPresent(Store.id(name), (id, voter) -> {
            before.accept(voter);
            Voter now = voter.withWaiting(List.of());
            store.save(now, after);
            return now;
        });
    }

    /** Changes the votes of this month. The others stay as they are. */
    public Voter setMonthly(String name, IntUnaryOperator change) {
        Voter voter = voters.compute(Store.id(name), (id, old) -> {
            Voter now = old == null ? Voter.unknown(name) : old;
            return save(now.withMonthly(month(), change.applyAsInt(now.votesIn(month()))));
        });
        topUntil = 0;
        return voter;
    }

    public void resetMonth() {
        for (Voter voter : List.copyOf(voters.values())) {
            if (voter.votesIn(month()) > 0) setMonthly(voter.name(), votes -> 0);
        }
    }

    /** Copies votes.db once a day. */
    public void backUpDaily() {
        int keep = plugin.settings().backups;
        if (keep > 0 && !voters.isEmpty()) store.backUp(backups(), keep, false, name -> { });
    }

    public void backUpNow(Consumer<@Nullable String> done) {
        store.backUp(backups(), plugin.settings().backups, true, done);
    }

    /** Null for someone who has never voted. */
    public @Nullable Voter find(String name) {
        return voters.get(Store.id(name));
    }

    public boolean votedWithin(Player player, double hours) {
        Voter voter = find(player.getName());
        return voter != null && System.currentTimeMillis() - voter.last() <= hours * 3_600_000;
    }

    /** The sites to vote on, which open with a click. */
    public void sendLinks(Audience to) {
        for (String link : plugin.settings().links) {
            plugin.messages().line(to, "vote.link", "link", Component.text(link.replaceAll("^https?://(www\\.)?|/$", "")).clickEvent(ClickEvent.openUrl(link)));
        }
    }

    /** Those with the most votes this month. Placeholders ask for it all the time, so it is up to 5 seconds old. */
    public List<Voter> top() {
        long now = System.currentTimeMillis();
        if (now < topUntil) return top;
        YearMonth month = month();
        List<Voter> best = voters.values().stream().filter(voter -> voter.votesIn(month) > 0)
                .sorted(Comparator.comparingInt((Voter voter) -> -voter.votesIn(month)).thenComparingLong(Voter::last)).limit(MOST_TOP).toList();
        top = best;
        topUntil = now + TOP_MILLIS;
        return best;
    }

    /** Votes for the next party so far. */
    public int counter() {
        return counter;
    }

    public void setCounter(int votes) {
        counter = votes;
        remember(COUNTER, votes);
    }

    /** Numbers that have to be there after a restart. */
    public void remember(String name, int value) {
        numbers.put(name, value);
        store.save(name, value);
    }

    public int remembered(String name) {
        return numbers.getOrDefault(name, 0);
    }

    public void close() {
        debts.forEach(this::giveBack);
        store.close();
    }
}
