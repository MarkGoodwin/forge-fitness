package dev.forge.fitness.widget

import dev.forge.fitness.system.DateReceiver
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class WidgetLogicTest {
    @Test fun rowsNeverOverflow() {
        for (h in 48..500 step 7) for (n in 0..12) {
            val rows = rowsThatFit(h.toFloat(), n)
            assertTrue(rows <= maxOf(n, 1))
            if (h >= 68) assertTrue("$h dp, $n items, $rows rows", rows * 48 + (if (n > rows) 20 else 0) <= h)
        }
    }
    @Test fun nextMidnightHandlesClockChanges() {
        val ny = ZoneId.of("America/New_York")
        fun hoursUntil(t: LocalDateTime, zone: ZoneId): Double { val now = t.atZone(zone); return (DateReceiver.nextMidnight(now) - now.toInstant().toEpochMilli()) / 3_600_000.0 }
        assertEquals(24.0, hoursUntil(LocalDateTime.of(2027, 1, 1, 0, 0), ny), .01)
        assertEquals("spring forward", 23.0, hoursUntil(LocalDateTime.of(2027, 3, 14, 0, 0), ny), .01)
        assertEquals("fall back", 25.0, hoursUntil(LocalDateTime.of(2027, 11, 7, 0, 0), ny), .01)
        // Some zones skip midnight itself: the day starts at 01:00.
        val cairo = ZoneId.of("Africa/Cairo"); val before = ZonedDateTime.of(2027, 4, 29, 23, 0, 0, 0, cairo)
        assertEquals(LocalDate.of(2027, 4, 30), Instant.ofEpochMilli(DateReceiver.nextMidnight(before)).atZone(cairo).toLocalDate())
    }
}
