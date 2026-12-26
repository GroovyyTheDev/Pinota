package dev.pinota.hooks;

import dev.pinota.PinotaPlugin;
import dev.pinota.TimeText;
import dev.pinota.votes.Voter;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** PlaceholderAPI values. The documentation has a table of them. */
public final class Placeholders extends PlaceholderExpansion {

    private static final Pattern TOP = Pattern.compile("top_(\\d{1,2})_(name|votes)");
    private static final Pattern MISSING = Pattern.compile("votes_month_left_(\\d{1,6})");

    private final PinotaPlugin plugin;

    public Placeholders(PinotaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "pinota";
    }

    @Override
    public @NotNull String getAuthor() {
        return "Groovified";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    /** So it goes away together with this plugin. */
    @Override
    public @NotNull String getRequiredPlugin() {
        return plugin.getName();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onRequest(@Nullable OfflinePlayer player, @NotNull String request) {
        int goal = plugin.settings().goal;
        switch (request) {
            case "party_votes": return String.valueOf(plugin.votes().counter());
            case "party_goal": return String.valueOf(goal);
            case "party_left": return String.valueOf(goal == 0 ? 0 : Math.max(0, goal - plugin.votes().counter()));
            case "party_on": return String.valueOf(plugin.party().isOn());
            case "party_next":
                ZonedDateTime next = plugin.party().next();
                return next == null ? "-" : TimeText.until(next);
            default: break;
        }
        Matcher top = TOP.matcher(request);
        if (top.matches()) {
            List<Voter> best = plugin.votes().top();
            int rank = Integer.parseInt(top.group(1));
            if (rank < 1 || rank > best.size()) return "-";
            Voter voter = best.get(rank - 1);
            return top.group(2).equals("name") ? voter.name() : String.valueOf(voter.votesIn(plugin.votes().month()));
        }

        String name = player == null ? null : player.getName();
        if (name == null) return "";
        Voter voter = plugin.votes().find(name);
        int month = voter == null ? 0 : voter.votesIn(plugin.votes().month());
        Matcher missing = MISSING.matcher(request);
        if (missing.matches()) return String.valueOf(Math.max(0, Integer.parseInt(missing.group(1)) - month));
        return switch (request) {
            case "votes" -> String.valueOf(voter == null ? 0 : voter.total());
            case "votes_month" -> String.valueOf(month);
            case "votes_waiting" -> String.valueOf(voter == null ? 0 : voter.waiting().size());
            case "visibility" -> player instanceof Player online && plugin.hidden().wants(online) ? "hidden" : "visible";
            default -> null;
        };
    }
}
