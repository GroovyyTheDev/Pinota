package dev.pinota;

import java.time.Duration;
import java.time.ZonedDateTime;

/** Writes how long something takes. */
public final class TimeText {

    private TimeText() {
    }

    /** Such as 4:05. */
    public static String clock(int seconds) {
        return seconds / 60 + (seconds % 60 < 10 ? ":0" : ":") + seconds % 60;
    }

    /** Such as 2d 3h or 14m. */
    public static String until(ZonedDateTime time) {
        long minutes = Math.max(1, (Duration.between(ZonedDateTime.now(), time).toSeconds() + 59) / 60);
        long days = minutes / 1440;
        long hours = minutes / 60 % 24;
        if (days > 0) return days + "d" + (hours == 0 ? "" : " " + hours + "h");
        return (hours == 0 ? "" : hours + "h ") + minutes % 60 + "m";
    }
}
