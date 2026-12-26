package dev.pinota.party;

import org.jetbrains.annotations.Nullable;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** When parties start by themselves. */
public record Schedule(List<Entry> entries) {

    /** @param day null for every day */
    public record Entry(@Nullable DayOfWeek day, LocalTime time) {

        ZonedDateTime after(ZonedDateTime now) {
            // a day has the time twice or never when the clocks change, and java.time takes care of that
            ZonedDateTime next = now.with(time);
            while (!next.isAfter(now) || day != null && next.getDayOfWeek() != day) next = next.plusDays(1).with(time);
            return next;
        }
    }

    private static final Pattern LINE = Pattern.compile("(?:([a-z]+)\\s+)?(\\d{1,2}):(\\d{2})");

    public static Schedule read(List<String> lines, List<String> problems) {
        List<Entry> entries = new ArrayList<>();
        for (String line : lines) {
            Matcher parts = LINE.matcher(line.trim().toLowerCase(Locale.ROOT));
            try {
                if (!parts.matches()) throw new DateTimeException("");
                String day = parts.group(1);
                entries.add(new Entry(day == null || day.equals("daily") ? null : day(day),
                        LocalTime.of(Integer.parseInt(parts.group(2)), Integer.parseInt(parts.group(3)))));
            } catch (DateTimeException e) {
                problems.add("config.yml: party.schedule: '" + line + "' is not a time. Write it like \"sat 18:00\" or \"daily 20:30\"");
            }
        }
        return new Schedule(List.copyOf(entries));
    }

    private static DayOfWeek day(String name) {
        for (DayOfWeek day : DayOfWeek.values()) {
            if (name.length() >= 3 && day.name().toLowerCase(Locale.ROOT).startsWith(name)) return day;
        }
        throw new DateTimeException("");
    }

    /** The first time after now, or null if nothing is planned. */
    public @Nullable ZonedDateTime next(ZonedDateTime now) {
        return entries.stream().map(entry -> entry.after(now)).min(Comparator.naturalOrder()).orElse(null);
    }
}
