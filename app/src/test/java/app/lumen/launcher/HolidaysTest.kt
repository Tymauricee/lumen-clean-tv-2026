package app.lumen.launcher

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.LocalDate

class HolidaysTest {

    @Before
    fun german() { Lang.mode = Language.DE }

    @After
    fun reset() { Lang.mode = Language.AUTO }

    @Test
    fun easterSundays() {
        assertEquals(LocalDate.of(2024, 3, 31), Holidays.easter(2024))
        assertEquals(LocalDate.of(2025, 4, 20), Holidays.easter(2025))
        assertEquals(LocalDate.of(2026, 4, 5), Holidays.easter(2026))
        assertEquals(LocalDate.of(2027, 3, 28), Holidays.easter(2027))
        assertEquals(LocalDate.of(2038, 4, 25), Holidays.easter(2038))   // the latest possible date
    }

    @Test
    fun nationalHolidaysNeedNoState() {
        assertEquals("1. Weihnachtstag", Holidays.on(LocalDate.of(2026, 12, 25), null)?.name)
        assertEquals("Christi Himmelfahrt", Holidays.on(LocalDate.of(2026, 5, 14), null)?.name)
        assertNull(Holidays.on(LocalDate.of(2026, 6, 4), null))   // Fronleichnam is regional
    }

    @Test
    fun regionalHolidays() {
        assertEquals("Fronleichnam", Holidays.on(LocalDate.of(2026, 6, 4), "Nordrhein-Westfalen")?.name)
        assertNull(Holidays.on(LocalDate.of(2026, 10, 31), "Nordrhein-Westfalen"))
        assertEquals("Reformationstag", Holidays.on(LocalDate.of(2026, 10, 31), "Niedersachsen")?.name)
        // Buß- und Bettag: the Wednesday before 23 November
        assertEquals("Buß- und Bettag", Holidays.on(LocalDate.of(2026, 11, 18), "Sachsen")?.name)
    }

    @Test
    fun assumptionDayInSaarlandAndBavaria() {
        val day = LocalDate.of(2026, 8, 15)
        assertNotNull(Holidays.on(day, "Saarland"))
        assertNotNull(Holidays.on(day, "Bayern"))
        assertNull(Holidays.on(day, "Hessen"))
    }

    @Test
    fun stateNamesInGermanAndEnglish() {
        assertEquals("NW", Holidays.stateCode("Nordrhein-Westfalen"))
        assertEquals("NW", Holidays.stateCode("North Rhine-Westphalia"))
        assertEquals("BY", Holidays.stateCode(" Bavaria "))
        assertNull(Holidays.stateCode("Bretagne"))
    }

    @Test
    fun namesInEnglish() {
        Lang.mode = Language.EN
        assertEquals("Christmas Day", Holidays.on(LocalDate.of(2026, 12, 25), null)?.name)
        assertEquals("Corpus Christi", Holidays.on(LocalDate.of(2026, 6, 4), "North Rhine-Westphalia")?.name)
        assertEquals("Day of Repentance and Prayer", Holidays.on(LocalDate.of(2026, 11, 18), "Saxony")?.name)
    }
}
