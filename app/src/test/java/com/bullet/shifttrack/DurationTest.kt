package com.bullet.shifttrack
import org.junit.Test
import org.junit.Assert.assertEquals
import com.bullet.shifttrack.domain.formatDuration
class DurationTest {
 @Test fun zero() { assertEquals("00:00:00", formatDuration(0L)) }
 @Test fun hour() { assertEquals("01:00:00", formatDuration(3600000L)) }
}
