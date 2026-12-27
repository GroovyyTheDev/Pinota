package dev.pinota;

import dev.pinota.votes.Voter;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.Nullable;

import java.time.ZonedDateTime;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What is known about votes and parties, by the names that placeholders and menus use. */
public final class Facts {

    private static final Set<String> NAMES = Set.of("party_votes", "party_goal", "party_left", "party_on", "party_next", "vote_links",
            "votes", "votes_month", "votes_waiting", "visibility");
    private static final Pattern TOP = Pattern.compile("top_(\\d{1,2})_(name|votes)");
    private static final Pattern MISSING = Pattern.compile("votes_month_left_(\\d{1,6})");

    private Facts() {
    }

    public static boolean has(String name) {
        return NAMES.contains(name) || TOP.matcher(name).matches() || MISSING.matcher(name).matches();
    }

    /**
     * @param player null if it is about nobody
     * @return null if there is no such name
     */
    public static @Nullable String of(PinotaPlugin plugin, @Nullable OfflinePlayer player, String name) {
        int goal = plugin.settings().goal;
        switch (name) {
            case "party_votes": return String.valueOf(plugin.votes().counter());
            case "party_goal": return String.valueOf(goal);
            case "party_left": return String.valueOf(goal == 0 ? 0 : Math.max(0, goal - plugin.votes().counter()));
            case "party_on": return String.valueOf(plugin.party().isOn());
            case "party_next":
                ZonedDateTime next = plugin.party().next();
                return next == null ? "-" : TimeText.until(next);
            case "vote_links": return String.valueOf(plugin.settings().links.size());
            default: break;
        }
        Matcher top = TOP.matcher(name);
        if (top.matches()) {
            List<Voter> best = plugin.votes().top();
            int rank = Integer.parseInt(top.group(1));
            if (rank < 1 || rank > best.size()) return "-";
            Voter voter = best.get(rank - 1);
            return top.group(2).equals("name") ? voter.name() : String.valueOf(voter.votesIn(plugin.votes().month()));
        }

        String who = player == null ? null : player.getName();
        if (who == null) return "";
        Voter voter = plugin.votes().find(who);
        int month = voter == null ? 0 : voter.votesIn(plugin.votes().month());
        Matcher missing = MISSING.matcher(name);
        if (missing.matches()) return String.valueOf(Math.max(0, Integer.parseInt(missing.group(1)) - month));
        return switch (name) {
            case "votes" -> String.valueOf(voter == null ? 0 : voter.total());
            case "votes_month" -> String.valueOf(month);
            case "votes_waiting" -> String.valueOf(voter == null ? 0 : voter.waiting().size());
            case "visibility" -> player instanceof Player online && plugin.hidden().wants(online) ? "hidden" : "visible";
            default -> null;
        };
    }
}
