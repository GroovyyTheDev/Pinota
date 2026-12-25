package dev.pinota.votes;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * What is known about someone who votes.
 *
 * @param name    as it was written in the last vote
 * @param month   the month that {@code monthly} counts
 * @param waiting the sites of the votes whose rewards they have not got yet
 * @param last    when they voted last, in milliseconds
 */
public record Voter(String name, int total, YearMonth month, int monthly, List<String> waiting, long last) {

    static Voter unknown(String name) {
        return new Voter(name, 0, YearMonth.of(2000, 1), 0, List.of(), 0);
    }

    Voter vote(String name, YearMonth now, long time) {
        return new Voter(name, total + 1, now, in(now) + 1, waiting, time);
    }

    Voter waitFor(String site) {
        List<String> more = new ArrayList<>(waiting);
        more.add(site);
        return withWaiting(List.copyOf(more));
    }

    Voter withWaiting(List<String> sites) {
        return new Voter(name, total, month, monthly, sites, last);
    }

    Voter withMonthly(YearMonth now, int votes) {
        return new Voter(name, total, now, Math.max(0, votes), waiting, last);
    }

    /** The votes in a month. Nothing has to be reset when a new one starts. */
    public int in(YearMonth now) {
        return month.equals(now) ? monthly : 0;
    }
}
