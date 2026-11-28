package app.lumen.launcher

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class BriefingTest {

    @Before
    fun german() { Lang.mode = Language.DE }

    @After
    fun reset() { Lang.mode = Language.AUTO }

    private fun hour(t: String, temp: Double = 18.0, code: Int = 1, gust: Double = 10.0, cloud: Int = 20, pop: Int = 0) =
        Weather.Hour(LocalDateTime.parse(t), temp, temp, pop, 0.0, code, gust, 0.0, cloud)

    private fun day(d: String, max: Double = 22.0, uv: Double = 3.0) =
        Weather.Day(LocalDate.parse(d), 1, max, 10.0, max, 10.0, 0, 0.0, null, null, uv, 10.0, 50_000.0)

    private fun weather(hours: List<Weather.Hour>, days: List<Weather.Day>) =
        Weather(Weather.Now(15.0, 15.0, 1, false, 5.0), hours, days)

    /** Hourly data for a whole day, every hour the same. */
    private fun allDay(date: String, gust: Double = 10.0, cloud: Int = 20) =
        (0..23).map { hour("%sT%02d:00".format(date, it), gust = gust, cloud = cloud) }

    @Test
    fun eveningHintsAreAboutTomorrowAndSaySo() {
        val now = LocalDateTime.parse("2026-07-01T21:00")
        val w = weather(allDay("2026-07-02", gust = 70.0), listOf(day("2026-07-02", uv = 7.0)))
        val hints = Briefing.build(now, w, null, .3)
        val storm = hints.firstOrNull { it.title.contains("Sturmböen") }
        assertNotNull(storm)
        assertTrue(storm!!.title, storm.title.startsWith("Morgen"))
        Briefing.build(now, weather(allDay("2026-07-02"), listOf(day("2026-07-02", uv = 7.0))), null, .3)
            .first { it.title.contains("UV") }
            .let { assertTrue(it.title, it.title.startsWith("Morgen")) }
    }

    @Test
    fun saturdayMeansShoppingToday() {
        val hints = Briefing.build(LocalDateTime.parse("2026-11-28T10:00"), null, null, .3)
        val h = hints.first { it.topic == "Einkauf" }
        assertEquals("Heute einkaufen", h.title)
        assertEquals("Morgen ist Sonntag", h.detail)
    }

    @Test
    fun longWeekendInBavaria() {
        // Friday before Mariä Himmelfahrt (Saturday) and Sunday
        val h = Briefing.build(LocalDateTime.parse("2026-08-14T10:00"), null, "Bayern", .3).first { it.topic == "Einkauf" }
        assertEquals("Heute einkaufen", h.title)
        assertTrue(h.detail, h.detail.startsWith("Die nächsten 2 Tage geschlossen"))
    }

    @Test
    fun afterMidnightTonightIsTheNightThatAlreadyBegan() {
        // Perseids peak on 12 August; the night from the 12th to the 13th is clear, the next one cloudy
        val hours = (21..23).map { hour("2026-08-12T%02d:00".format(it), cloud = 5) } +
            (0..3).map { hour("2026-08-13T%02d:00".format(it), cloud = 5) } +
            (21..23).map { hour("2026-08-13T%02d:00".format(it), cloud = 95) }
        val hints = Briefing.build(LocalDateTime.parse("2026-08-13T01:00"), weather(hours, emptyList()), null, .2)
        assertTrue(hints.joinToString { it.title }, hints.any { it.title == "Perseiden heute Nacht" })
    }

    @Test
    fun christmasEveOnASundayHasNoEarlyClosing() {
        val hints = Briefing.build(LocalDateTime.parse("2028-12-24T10:00"), null, null, .3)
        assertTrue(hints.joinToString { it.title }, hints.none { it.title.contains("schließen früh") })
        // on a weekday it does
        assertTrue(Briefing.build(LocalDateTime.parse("2026-12-24T10:00"), null, null, .3).any { it.title.contains("schließen früh") })
    }

    @Test
    fun eveningTextsReadAsSentences() {
        // tomorrow morning is cold: "Morgen früh kalt", not "Morgen Kalt am Morgen"
        val hours = (6..22).map { hour("2026-01-15T%02d:00".format(it), temp = if (it < 10) -3.0 else 6.0) }
        val hints = Briefing.build(LocalDateTime.parse("2026-01-14T21:00"), weather(hours, listOf(day("2026-01-15", max = 6.0))), null, .3)
        assertTrue(hints.joinToString { it.title }, hints.any { it.title == "Morgen früh kalt" })
        assertTrue(hints.none { it.title.contains("Morgen Kalt") || it.title.contains("am Morgen") })
    }

    @Test
    fun snowIsNotCalledRain() {
        // heavy snow in the morning, a little rain later: the rain hint must not start at a snow hour
        val hours = (6..22).map {
            val snow = it in 8..12
            hour("2026-01-15T%02d:00".format(it), temp = 0.5, code = if (snow) 73 else if (it in 15..16) 61 else 3, pop = if (snow || it in 15..16) 80 else 10)
        }.map { h -> if (h.code == 73) Weather.Hour(h.time, h.temp, h.feels, h.pop, .8, h.code, h.gust, h.uv, h.cloud) else h }
        val hints = Briefing.build(LocalDateTime.parse("2026-01-15T07:00"), weather(hours, listOf(day("2026-01-15", max = 2.0))), null, .3)
        val titles = hints.joinToString { it.title }
        assertTrue(titles, hints.any { it.title == "Schnee ab 8 Uhr" })
        assertTrue(titles, hints.none { it.title.startsWith("Regen ab 8") })
    }

    @Test
    fun atMostThreeHintsMostImportantFirst() {
        val now = LocalDateTime.parse("2026-12-24T09:00")
        val hours = (6..22).map { hour("2026-12-24T%02d:00".format(it), temp = -3.0, code = 71, gust = 70.0, pop = 90) }
        val hints = Briefing.build(now, weather(hours, listOf(day("2026-12-24", max = -1.0))), "Nordrhein-Westfalen", .5)
        assertEquals(3, hints.size)
        assertTrue(hints.zipWithNext().all { (a, b) -> a.score >= b.score })
    }

    @Test
    fun englishPutsTomorrowLast() {
        Lang.mode = Language.EN
        val now = LocalDateTime.parse("2026-07-01T21:00")
        val hints = Briefing.build(now, weather(allDay("2026-07-02", gust = 70.0), listOf(day("2026-07-02"))), null, .3)
        assertTrue(hints.joinToString { it.title }, hints.any { it.title == "Gale-force gusts up to 70 km/h tomorrow" })
        val snow = (6..22).map { hour("2026-01-15T%02d:00".format(it), temp = 0.5, code = if (it in 8..12) 73 else 3, pop = 80) }
        val morning = Briefing.build(LocalDateTime.parse("2026-01-15T07:00"), weather(snow, listOf(day("2026-01-15", max = 2.0))), null, .3)
        assertTrue(morning.joinToString { it.title }, morning.any { it.title == "Snow from 8:00" })
        val shop = Briefing.build(LocalDateTime.parse("2026-11-28T10:00"), null, null, .3).first { it.topic == "Shopping" }
        assertEquals("Shop today", shop.title)
        assertEquals("Tomorrow is Sunday", shop.detail)
    }

    @Test
    fun outsideGermanyNoShopHoursOrGermanHolidays() {
        // a Saturday, and German Unity Day: neither matters in London
        val saturday = Briefing.build(LocalDateTime.parse("2026-11-28T10:00"), null, null, .3, germany = false)
        assertTrue(saturday.joinToString { it.title }, saturday.none { it.topic == "Einkauf" })
        val unity = Briefing.build(LocalDateTime.parse("2026-10-03T10:00"), null, null, .3, germany = false)
        assertTrue(unity.joinToString { it.title }, unity.none { it.topic == "Feiertag" })
        val greeting = Greeter.pick(LocalDateTime.parse("2026-10-03T10:00"), null, "", null, emptyList(), germany = false)
        assertTrue(greeting.key, greeting.key != "hol")
    }

    @Test
    fun clocksChangeByTheDeviceZone() {
        val berlin = ZoneId.of("Europe/Berlin")
        val newYork = ZoneId.of("America/New_York")
        // Europe: the last Sunday of March is 29 March 2026, clocks go forward
        val spring = Briefing.build(LocalDateTime.parse("2026-03-28T10:00"), null, null, .3, zone = berlin).first { it.topic == "Kalender" }
        assertEquals("Uhren eine Stunde vor", spring.detail)
        // the US changed three weeks earlier, on 8 March
        assertTrue(Briefing.build(LocalDateTime.parse("2026-03-28T10:00"), null, null, .3, zone = newYork).none { it.topic == "Kalender" })
        assertTrue(Briefing.build(LocalDateTime.parse("2026-03-07T10:00"), null, null, .3, zone = newYork).any { it.topic == "Kalender" })
        // autumn in Europe: 25 October, back
        val autumn = Briefing.build(LocalDateTime.parse("2026-10-24T10:00"), null, null, .3, zone = berlin).first { it.topic == "Kalender" }
        assertEquals("Uhren eine Stunde zurück", autumn.detail)
        // a zone without daylight saving time never gets the hint
        assertTrue(Briefing.build(LocalDateTime.parse("2026-03-28T10:00"), null, null, .3, zone = ZoneId.of("America/Phoenix")).none { it.topic == "Kalender" })
    }
}
