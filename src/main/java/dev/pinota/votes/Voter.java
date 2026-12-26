package dev.pinota.votes;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * What is known about someone who votes.
 *
 * @param name    as it was written in the last vote
 * @param month   the month that {@code monthly} counts
 * @param waiting the votes whose rewards they have not got yet
 * @param last    when they voted last, in milliseconds
 */
public record Voter(String name, int total, YearMonth month, int monthly, List<Waiting> waiting, long last) {

    /**
     * A vote that is not paid yet.
     *
     * @param number how many votes the player had with it, or 0 if version 1.0.0 saved it
     */
    public record Waiting(String site, int number) {

        static Waiting read(String line) {
            int colon = line.lastIndexOf(':'); // the name of a site never has one
            return colon < 0 ? new Waiting(line, 0) : new Waiting(line.substring(0, colon), Integer.parseInt(line.substring(colon + 1)));
        }

        String write() {
            return number == 0 ? site : site + ":" + number;
        }
    }

    static Voter unknown(String name) {
        return new Voter(name, 0, YearMonth.of(2000, 1), 0, List.of(), 0);
    }

    Voter vote(String name, YearMonth now, long time) {
        return new Voter(name, total + 1, now, votesIn(now) + 1, waiting, time);
    }

    Voter waitFor(Waiting vote) {
        List<Waiting> more = new ArrayList<>(waiting);
        more.add(vote);
        return withWaiting(more);
    }

    Voter withWaiting(List<Waiting> votes) {
        return new Voter(name, total, month, monthly, List.copyOf(votes), last);
    }

    Voter withMonthly(YearMonth now, int votes) {
        return new Voter(name, total, now, Math.max(0, votes), waiting, last);
    }

    /** The votes in a month. Nothing has to be reset when a new one starts. */
    public int votesIn(YearMonth now) {
        return month.equals(now) ? monthly : 0;
    }
}
