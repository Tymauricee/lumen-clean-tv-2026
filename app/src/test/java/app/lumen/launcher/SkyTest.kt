package app.lumen.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class SkyTest {
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    // Berlin
    private val lat = 52.52
    private val lon = 13.405

    @Test
    fun noonSunAtTheSolstices() {
        // highest sun: 90 - 52.52 + 23.44 = 60.9 degrees in June, 14.0 in December
        assertEquals(60.9, Sky.sun(ms("2025-06-21T11:08:00Z"), lat, lon).elevationDeg, .6)
        assertEquals(14.0, Sky.sun(ms("2025-12-21T11:05:00Z"), lat, lon).elevationDeg, .6)
    }

    @Test
    fun hourAngleIsZeroAtSolarNoon() {
        assertEquals(0.0, Sky.sun(ms("2025-06-21T11:08:00Z"), lat, lon).hourAngleDeg, 2.0)
    }

    @Test
    fun sunIsDownAtMidnight() {
        assertTrue(Sky.sun(ms("2025-12-21T23:00:00Z"), lat, lon).elevationDeg < -40)
    }

    @Test
    fun moonPhases() {
        assertTrue(Sky.moonLight(ms("2024-01-25T17:54:00Z")) > .97)   // full moon
        assertTrue(Sky.moonLight(ms("2024-01-11T11:57:00Z")) < .03)   // new moon
        assertEquals(.5, Sky.moonLight(ms("2024-01-18T03:53:00Z")), .08)   // first quarter
    }
}
