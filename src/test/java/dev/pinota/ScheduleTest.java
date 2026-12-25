package dev.pinota;

import dev.pinota.party.Schedule;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScheduleTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private final List<String> problems = new ArrayList<>();

    private ZonedDateTime next(ZonedDateTime now, String... lines) {
        return Schedule.read(List.of(lines), problems).next(now);
    }

    @Test
    void theNearestTimeIsNext() {
        ZonedDateTime friday = ZonedDateTime.of(2026, 12, 25, 19, 0, 0, 0, BERLIN);
        assertEquals(friday.withHour(20).withMinute(30), next(friday, "sat 18:00", "daily 20:30"));
        assertEquals(friday.plusDays(1).withHour(18), next(friday, "saturday 18:00"));
        assertEquals(friday.plusDays(7), next(friday, "fri 19:00")); // not the one that is right now
        assertEquals(friday.plusDays(1), next(friday, "19:00"));
        assertTrue(problems.isEmpty());
    }

    @Test
    void clocksThatChange() {
        // 2:30 does not exist on this night
        ZonedDateTime before = ZonedDateTime.of(2026, 3, 29, 1, 0, 0, 0, BERLIN);
        assertEquals(3, next(before, "daily 02:30").getHour());
        ZonedDateTime after = next(before, "daily 02:30");
        assertEquals(ZonedDateTime.of(2026, 3, 30, 2, 30, 0, 0, BERLIN), next(after, "daily 02:30"));
    }

    @Test
    void mistakes() {
        assertNull(next(ZonedDateTime.now(BERLIN), "someday 18:00", "sat 25:00", "18"));
        assertEquals(3, problems.size());
    }
}
