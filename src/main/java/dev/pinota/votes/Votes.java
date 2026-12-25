package dev.pinota.votes;

import dev.pinota.Messages;
import dev.pinota.PinotaPlugin;
import dev.pinota.Settings;
import dev.pinota.reward.Rewards;
import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.sql.SQLException;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.IntUnaryOperator;
import java.util.regex.Pattern;

/** Counts votes, pays for them and tells the party about them. Votes come in on the global thread. */
public final class Votes {

    /** Sites send whatever someone typed there, and it ends up in commands of the console. The rest is for Bedrock names. */
    private static final Pattern NAME = Pattern.compile("[.*!+~-]?[A-Za-z0-9_]{1,20}");
    private static final String COUNTER = "party";
    private static final long SAME_VOTE_MILLIS = 600_000;

    private final PinotaPlugin plugin;
    private final Store store;
    private final Map<String, Voter> voters;
    /** Counts that are still there after a restart. */
    private final Map<String, Integer> numbers;
    private final Map<String, Integer> unsaid = new HashMap<>();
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
        Voter voter = voters.compute(Store.id(name), (id, old) -> {
            Voter now = (old == null ? Voter.unknown(written) : old).vote(written, month(), time);
            boolean waits = online == null && settings.keepOffline && (settings.maxWaiting == 0 || now.waiting().size() < settings.maxWaiting);
            return waits ? now.waitFor(cleanSite) : now;
        });
        store.save(voter);
        topUntil = 0;

        if (settings.goal > 0) {
            int votes = counter + 1;
            setCounter(votes % settings.goal);
            for (int i = votes / settings.goal; i > 0; i--) plugin.party().start(null, null);
        }
        if (online != null) {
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

    private void say(String name) {
        int count = unsaid.remove(name);
        int goal = plugin.settings().goal;
        plugin.messages().send(Messages.everyone(), count == 1 ? "vote.one" : "vote.several", "player", name, "count", count, "progress",
                goal == 0 ? "" : plugin.messages().component("vote.progress", "votes", counter, "goal", goal));
    }

    private void pay(Player player, String site, boolean wasOffline, int number) {
        Object[] values = {"player", player.getName(), "votes", number, "site", site};
        plugin.settings().voteRewards.give(plugin, player, site, wasOffline, values);
        Rewards milestone = plugin.settings().milestones.get(number);
        if (milestone == null) return;
        plugin.messages().send(Messages.everyone(), "vote.milestone", values);
        milestone.give(plugin, player, site, wasOffline, values);
    }

    /** Gives a player what they voted for while they were away. */
    public void payWaiting(Player player) {
        // first it is gone, then it is paid: if the server stops in between, nobody gets it twice
        List<String> sites = clearWaiting(player.getName());
        if (sites.isEmpty()) return;
        plugin.messages().send(player, "vote.back", "count", sites.size());
        int number = voters.get(Store.id(player.getName())).total() - sites.size();
        for (String site : sites) pay(player, site, true, ++number);
    }

    /** @return the votes whose rewards were waiting */
    public List<String> clearWaiting(String name) {
        Voter voter = find(name);
        if (voter == null || voter.waiting().isEmpty()) return List.of();
        Voter paid = voter.withWaiting(List.of());
        if (!voters.replace(Store.id(name), voter, paid)) return clearWaiting(name); // a vote came in between
        store.save(paid);
        return voter.waiting();
    }

    /** Changes the votes of this month. The others stay as they are. */
    public Voter setMonthly(String name, IntUnaryOperator change) {
        Voter voter = voters.compute(Store.id(name), (id, old) -> {
            Voter now = old == null ? Voter.unknown(name) : old;
            return now.withMonthly(month(), change.applyAsInt(now.in(month())));
        });
        store.save(voter);
        topUntil = 0;
        return voter;
    }

    /** Everyone starts this month at zero again. */
    public void resetMonth() {
        for (Voter voter : List.copyOf(voters.values())) {
            if (voter.in(month()) > 0) setMonthly(voter.name(), votes -> 0);
        }
    }

    /** Copies votes.db once a day. */
    public void backUpDaily() {
        int keep = plugin.settings().backups;
        if (keep > 0 && !voters.isEmpty()) store.backUp(plugin.getDataPath().resolve("backups"), keep, false, name -> { });
    }

    public void backUpNow(Consumer<@Nullable String> done) {
        store.backUp(plugin.getDataPath().resolve("backups"), Math.max(1, plugin.settings().backups), true, done);
    }

    /** Null for someone who has never voted. */
    public @Nullable Voter find(String name) {
        return voters.get(Store.id(name));
    }

    public boolean votedWithin(Player player, double hours) {
        Voter voter = find(player.getName());
        return voter != null && System.currentTimeMillis() - voter.last() <= hours * 3_600_000;
    }

    /** Those with the most votes this month. Placeholders ask for it all the time, so it is kept for a few seconds. */
    public List<Voter> top() {
        long now = System.currentTimeMillis();
        if (now < topUntil) return top;
        YearMonth month = month();
        List<Voter> best = voters.values().stream().filter(voter -> voter.in(month) > 0)
                .sorted(Comparator.comparingInt((Voter voter) -> -voter.in(month)).thenComparingLong(Voter::last)).limit(10).toList();
        top = best;
        topUntil = now + 5000;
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
        store.close();
    }
}
