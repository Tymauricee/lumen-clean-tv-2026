package app.lumen.launcher

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt
import kotlin.random.Random

/** One line of the daily briefing: a topic, a short statement and the detail behind it. */
class Hint(val topic: String, val title: String, val detail: String, val score: Int)

/** German public holidays, regional ones once the state (Bundesland) is known. */
object Holidays {
    class Holiday(val date: LocalDate, val name: String)

    fun on(date: LocalDate, state: String?): Holiday? = forYear(date.year, state).firstOrNull { it.date == date }

    fun forYear(year: Int, stateName: String?): List<Holiday> {
        val st = stateCode(stateName)
        val e = easter(year)
        val list = mutableListOf(
            Holiday(LocalDate.of(year, 1, 1), tr("Neujahr", "New Year's Day")),
            Holiday(e.minusDays(2), tr("Karfreitag", "Good Friday")),
            Holiday(e.plusDays(1), tr("Ostermontag", "Easter Monday")),
            Holiday(LocalDate.of(year, 5, 1), tr("Tag der Arbeit", "May Day")),
            Holiday(e.plusDays(39), tr("Christi Himmelfahrt", "Ascension Day")),
            Holiday(e.plusDays(50), tr("Pfingstmontag", "Whit Monday")),
            Holiday(LocalDate.of(year, 10, 3), tr("Tag der Deutschen Einheit", "German Unity Day")),
            Holiday(LocalDate.of(year, 12, 25), tr("1. Weihnachtstag", "Christmas Day")),
            Holiday(LocalDate.of(year, 12, 26), tr("2. Weihnachtstag", "Boxing Day")),
        )
        if (st != null) {
            if (st in setOf("BW", "BY", "ST")) list += Holiday(LocalDate.of(year, 1, 6), tr("Heilige Drei Könige", "Epiphany"))
            if (st in setOf("BE", "MV")) list += Holiday(LocalDate.of(year, 3, 8), tr("Frauentag", "Women's Day"))
            if (st in setOf("BW", "BY", "HE", "NW", "RP", "SL")) list += Holiday(e.plusDays(60), tr("Fronleichnam", "Corpus Christi"))
            // Bavaria: in the mostly Catholic communities, which is most of the state
            if (st == "SL" || st == "BY") list += Holiday(LocalDate.of(year, 8, 15), tr("Mariä Himmelfahrt", "Assumption Day"))
            if (st == "TH") list += Holiday(LocalDate.of(year, 9, 20), tr("Weltkindertag", "Children's Day"))
            if (st in setOf("BB", "HB", "HH", "MV", "NI", "SN", "ST", "SH", "TH")) {
                list += Holiday(LocalDate.of(year, 10, 31), tr("Reformationstag", "Reformation Day"))
            }
            if (st in setOf("BW", "BY", "NW", "RP", "SL")) list += Holiday(LocalDate.of(year, 11, 1), tr("Allerheiligen", "All Saints' Day"))
            if (st == "SN") {
                list += Holiday(LocalDate.of(year, 11, 23).with(TemporalAdjusters.previous(DayOfWeek.WEDNESDAY)), tr("Buß- und Bettag", "Day of Repentance and Prayer"))
            }
        }
        return list
    }

    /** Anonymous Gregorian algorithm. */
    fun easter(y: Int): LocalDate {
        val a = y % 19
        val b = y / 100
        val c = y % 100
        val d = b / 4
        val e = b % 4
        val f = (b + 8) / 25
        val g = (b - f + 1) / 3
        val h = (19 * a + b - d - g + 15) % 30
        val i = c / 4
        val k = c % 4
        val l = (32 + 2 * e + 2 * i - h - k) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val month = (h + l - 7 * m + 114) / 31
        val day = (h + l - 7 * m + 114) % 31 + 1
        return LocalDate.of(y, month, day)
    }

    fun stateCode(name: String?): String? {
        val n = name?.trim()?.lowercase() ?: return null
        return STATES[n]
    }

    private val STATES = mapOf(
        "baden-württemberg" to "BW", "baden-wurttemberg" to "BW", "bayern" to "BY", "bavaria" to "BY",
        "berlin" to "BE", "brandenburg" to "BB", "bremen" to "HB", "hamburg" to "HH", "hessen" to "HE", "hesse" to "HE",
        "mecklenburg-vorpommern" to "MV", "mecklenburg-western pomerania" to "MV", "niedersachsen" to "NI", "lower saxony" to "NI",
        "nordrhein-westfalen" to "NW", "north rhine-westphalia" to "NW", "rheinland-pfalz" to "RP", "rhineland-palatinate" to "RP",
        "saarland" to "SL", "sachsen" to "SN", "saxony" to "SN", "sachsen-anhalt" to "ST", "saxony-anhalt" to "ST",
        "schleswig-holstein" to "SH", "thüringen" to "TH", "thuringia" to "TH",
    )
}

/**
 * The daily briefing: only facts that change what you do today, stated
 * plainly and ranked by how much they matter (severe weather, rain and
 * temperature, shops closing for a Sunday or holiday, clock changes, a clear
 * night sky). No advice-giving, no filler.
 */
object Briefing {
    private val WEATHER get() = tr("Wetter", "Weather")
    private val SEVERE get() = tr("Unwetter", "Severe weather")
    private val SHOPPING get() = tr("Einkauf", "Shopping")
    private val SKY get() = tr("Himmel", "Sky")

    /**
     * [germany]: the place is in Germany, so its holidays and Sunday shop hours apply.
     * [zone]: the device's time zone, whose rules say when the clocks change.
     */
    fun build(
        now: LocalDateTime, w: Weather?, state: String?, moonLight: Double,
        germany: Boolean = true, zone: ZoneId = ZoneId.systemDefault(),
    ): List<Hint> {
        val out = mutableListOf<Hint>()
        val today = now.toLocalDate()
        val tomorrowMode = now.hour >= 18
        val day = if (tomorrowMode) today.plusDays(1) else today

        if (w != null) weather(out, now, w, day, tomorrowMode)
        if (germany) errands(out, now, state)
        calendar(out, now, zone)
        if (w != null) sky(out, now, w, moonLight)

        if (out.isEmpty() && w != null) {
            val d = w.day(day)
            if (d != null && d.max in 15.0..25.0 && d.pop < 30) {
                val sky = Weather.describe(d.code)
                out += Hint(WEATHER, tr("$sky, bis ${Weather.deg(d.max)}", "$sky, up to ${Weather.deg(d.max)}"), "", 20)
            } else if (d?.sunrise != null && d.sunset != null) {
                val mins = (d.daylight / 60).roundToInt()
                out += Hint(
                    SKY,
                    tr("${mins / 60} Std. ${mins % 60} Min. Tageslicht", "${mins / 60} h ${mins % 60} min of daylight"),
                    tr("Sonne ${hm(d.sunrise)} bis ${hm(d.sunset)}", "Sun ${hm(d.sunrise)} to ${hm(d.sunset)}"),
                    10,
                )
            }
        }
        return out.sortedByDescending { it.score }.take(3)
    }

    private fun weather(out: MutableList<Hint>, now: LocalDateTime, w: Weather, day: LocalDate, tomorrowMode: Boolean) {
        val from = if (tomorrowMode) 6 else maxOf(now.hour, 6)
        val window = w.hours.filter { it.time.toLocalDate() == day && it.time.hour in from..22 }
        if (window.isEmpty()) return
        val d = w.day(day)
        // German puts "Morgen" first, English "tomorrow" last
        fun on(de: String, en: String) = when {
            Lang.de -> if (tomorrowMode) "Morgen $de" else de
            else -> if (tomorrowMode) "$en tomorrow" else en
        }
        fun at(h: Weather.Hour) = Lang.hour(h.time.hour)

        // severe weather first
        window.firstOrNull { Weather.isStorm(it.code) }?.let {
            out += Hint(SEVERE, on("Gewitter ab ${at(it)}", "Thunderstorms from ${at(it)}"), tr("Fenster schließen", "Close the windows"), 88)
        }
        val gust = window.maxOf { it.gust }
        val gusts = Units.speed(gust)
        if (gust >= 65) {
            out += Hint(SEVERE, on("Sturmböen bis $gusts", "Gale-force gusts up to $gusts"), tr("Lose Gegenstände draußen sichern", "Secure loose things outside"), 84)
        } else if (gust >= 45) {
            out += Hint(WEATHER, on("Böen bis $gusts", "Gusts up to $gusts"), "", 38)
        }

        // precipitation
        val snowy = window.filter { Weather.isSnow(it.code) }
        if (snowy.isNotEmpty()) {
            out += Hint(WEATHER, on("Schnee ab ${at(snowy.first())}", "Snow from ${at(snowy.first())}"), tr("Glatte Wege möglich", "Paths may be slippery"), 82)
        }
        // rain only: a snowy hour with a lot of precipitation is not "Regen"
        val wet = window.filter { !Weather.isSnow(it.code) && (Weather.isRain(it.code) || it.precip >= .3) && it.pop >= 45 }
        if (wet.isNotEmpty() && snowy.size < wet.size) {
            val raining = !tomorrowMode && Weather.isRain(w.now.code)
            val maxPop = wet.maxOf { it.pop }
            val chance = tr("$maxPop % Wahrscheinlichkeit", "$maxPop% chance")
            out += when {
                raining -> {
                    val dry = window.firstOrNull { it.time.isAfter(now) && it.pop < 30 && !Weather.isRain(it.code) }
                    val detail = if (dry != null) tr("Trocken ab etwa ${at(dry)}", "Dry from about ${at(dry)}") else tr("Bis in den Abend", "Until the evening")
                    Hint(WEATHER, tr("Es regnet", "It's raining"), detail, 80)
                }
                wet.size > window.size * .6 -> Hint(
                    WEATHER,
                    if (tomorrowMode) tr("Morgen Regen über den Tag", "Rain through the day tomorrow") else tr("Heute Regen über den Tag", "Rain through the day"),
                    chance, 80,
                )
                !tomorrowMode && wet.first().time.hour <= now.hour + 1 -> Hint(WEATHER, tr("Regen in der nächsten Stunde", "Rain within the hour"), chance, 80)
                else -> Hint(WEATHER, on("Regen ab ${at(wet.first())}", "Rain from ${at(wet.first())}"), chance, 80)
            }
        }

        // frost on wet roads
        val morning = window.filter { it.time.hour in 6..10 }
        val minMorning = morning.minOfOrNull { it.temp } ?: 99.0
        if (minMorning <= .5 && (wet.isNotEmpty() || snowy.isNotEmpty() || (d?.precip ?: 0.0) > .2)) {
            val title = if (tomorrowMode) tr("Morgen früh Glätte", "Icy roads tomorrow morning") else tr("Glätte am Morgen", "Icy roads this morning")
            out += Hint(WEATHER, title, tr("Frost auf nassen Straßen", "Frost on wet roads"), 78)
        }

        // temperature, by how it feels
        val feelsMin = window.minOf { it.feels }
        val feelsMax = window.maxOf { it.feels }
        val max = d?.max ?: window.maxOf { it.temp }
        val high = tr("Höchstens ${Weather.deg(max)}", "High of ${Weather.deg(max)}")
        when {
            max <= 0 -> out += Hint(WEATHER, on("Dauerfrost", "Below freezing all day"), high, 70)
            feelsMin <= 2 -> {
                val cold = window.minByOrNull { it.feels }!!
                val title = when {
                    !tomorrowMode && cold.time.hour < 11 -> tr("Kalt am Morgen", "Cold this morning")
                    !tomorrowMode && cold.time.hour >= 18 -> tr("Kalt am Abend", "Cold this evening")
                    !tomorrowMode -> tr("Kalt", "Cold today")
                    cold.time.hour < 11 -> tr("Morgen früh kalt", "Cold tomorrow morning")
                    cold.time.hour >= 18 -> tr("Morgen Abend kalt", "Cold tomorrow evening")
                    else -> tr("Morgen kalt", "Cold tomorrow")
                }
                out += Hint(WEATHER, title, tr("Gefühlt ${Weather.deg(feelsMin)}", "Feels like ${Weather.deg(feelsMin)}"), 62)
            }
            feelsMax < 12 -> out += Hint(WEATHER, if (tomorrowMode) tr("Morgen kühl", "Cool tomorrow") else tr("Kühl", "Cool today"), high, 34)
        }
        if (max >= 30) {
            out += Hint(WEATHER, if (tomorrowMode) tr("Morgen Hitze", "Hot tomorrow") else tr("Hitze", "Hot today"), tr("Bis ${Weather.deg(max)}", "Up to ${Weather.deg(max)}"), 66)
        } else if (max >= 25 && wet.isEmpty() && window.map { it.cloud }.average() < 50) {
            out += Hint(WEATHER, on("Badewetter", "Beach weather"), tr("Bis ${Weather.deg(max)} und Sonne", "Up to ${Weather.deg(max)} and sunny"), 50)
        }
        val uv = d?.uv ?: 0.0
        if (uv >= 6) {
            out += Hint(WEATHER, on("UV-Index ${uv.roundToInt()}", "UV index ${uv.roundToInt()}"), tr("Sonnenschutz zur Mittagszeit", "Sun protection around midday"), 44)
        }
        if (morning.any { it.code == 45 || it.code == 48 } && (tomorrowMode || now.hour <= 10)) {
            val title = if (tomorrowMode) tr("Morgen früh Nebel", "Fog tomorrow morning") else tr("Nebel am Morgen", "Fog this morning")
            out += Hint(WEATHER, title, tr("Eingeschränkte Sicht", "Poor visibility"), 42)
        }
    }

    /** Shops close on Sundays and public holidays in Germany. */
    private fun errands(out: MutableList<Hint>, now: LocalDateTime, state: String?) {
        val today = now.toLocalDate()
        fun closed(d: LocalDate) = d.dayOfWeek == DayOfWeek.SUNDAY || Holidays.on(d, state) != null
        val holidayToday = Holidays.on(today, state)
        // Christmas Eve and New Year's Eve close early, but not when they fall on a Sunday (closed anyway)
        if (today.monthValue == 12 && today.dayOfMonth in setOf(24, 31) && today.dayOfWeek != DayOfWeek.SUNDAY && now.hour < 14) {
            out += Hint(SHOPPING, tr("Läden schließen früh", "Shops close early"), tr("Meist um 14 Uhr", "Usually at 14:00"), 72)
        }
        if (holidayToday != null) {
            out += Hint(tr("Feiertag", "Holiday"), holidayToday.name, tr("Die meisten Läden sind geschlossen", "Most shops are closed"), 30)
            return
        }
        if (today.dayOfWeek == DayOfWeek.SUNDAY || now.hour >= 20) return
        val tomorrow = today.plusDays(1)
        if (!closed(tomorrow)) return
        var n = 0
        var d = tomorrow
        while (closed(d) && n < 4) { n++; d = d.plusDays(1) }
        val tomorrowHoliday = Holidays.on(tomorrow, state)
        val detail = when {
            n >= 2 -> {
                val names = (0 until n).mapNotNull { Holidays.on(tomorrow.plusDays(it.toLong()), state)?.name }
                tr("Die nächsten $n Tage geschlossen", "Closed for the next $n days") + if (names.isNotEmpty()) " (${names.joinToString(", ")})" else ""
            }
            tomorrowHoliday != null -> tr("Morgen ist ${tomorrowHoliday.name}", "Tomorrow is ${tomorrowHoliday.name}")
            else -> tr("Morgen ist Sonntag", "Tomorrow is Sunday")
        }
        out += Hint(SHOPPING, tr("Heute einkaufen", "Shop today"), detail, if (n >= 2 || tomorrowHoliday != null) 76 else 60)
    }

    /** The clocks change during the coming night, by the rules of the device's own time zone. */
    private fun calendar(out: MutableList<Hint>, now: LocalDateTime, zone: ZoneId) {
        val next = zone.rules.nextTransition(now.atZone(zone).toInstant()) ?: return
        val at = next.dateTimeBefore
        if (at.toLocalDate() != now.toLocalDate().plusDays(1) || at.hour > 4) return
        val detail = if (next.isGap) tr("Uhren eine Stunde vor", "Clocks go forward one hour") else tr("Uhren eine Stunde zurück", "Clocks go back one hour")
        out += Hint(tr("Kalender", "Calendar"), tr("Zeitumstellung heute Nacht", "Clocks change tonight"), detail, 58)
    }

    fun advent(d: LocalDate): Int? {
        if (d.dayOfWeek != DayOfWeek.SUNDAY) return null
        val fourth = LocalDate.of(d.year, 12, 25).with(TemporalAdjusters.previous(DayOfWeek.SUNDAY))
        val weeks = ChronoUnit.WEEKS.between(d, fourth)
        return if (weeks in 0..3) (4 - weeks).toInt() else null
    }

    private class Shower(val peak: LocalDate, val de: String, val en: String, val rate: Int)

    private val SHOWERS = listOf(
        Shower(LocalDate.of(2000, 1, 3), "Quadrantiden", "Quadrantids", 80),
        Shower(LocalDate.of(2000, 4, 22), "Lyriden", "Lyrids", 18),
        Shower(LocalDate.of(2000, 8, 12), "Perseiden", "Perseids", 100),
        Shower(LocalDate.of(2000, 10, 21), "Orioniden", "Orionids", 20),
        Shower(LocalDate.of(2000, 11, 17), "Leoniden", "Leonids", 15),
        Shower(LocalDate.of(2000, 12, 14), "Geminiden", "Geminids", 120),
    )

    private fun sky(out: MutableList<Hint>, now: LocalDateTime, w: Weather, moonLight: Double) {
        val today = now.toLocalDate()
        // after midnight "tonight" is the night that began yesterday evening
        val evening = if (now.hour < 3) today.minusDays(1) else today
        val night = w.hours.filter {
            val dt = it.time
            (dt.toLocalDate() == evening && dt.hour >= 21) || (dt.toLocalDate() == evening.plusDays(1) && dt.hour <= 3)
        }
        val clear = night.isNotEmpty() && night.map { it.cloud }.average() < 35
        if (now.hour >= 15 || now.hour < 3) {
            for (s in SHOWERS) {
                val peak = s.peak.withYear(evening.year)
                if (kotlin.math.abs(ChronoUnit.DAYS.between(peak, evening)) <= 1 && clear) {
                    out += Hint(
                        SKY,
                        tr("${s.de} heute Nacht", "${s.en} tonight"),
                        tr("Bis zu ${s.rate} Sternschnuppen pro Stunde, klarer Himmel", "Up to ${s.rate} meteors an hour, clear sky"),
                        if (s.rate >= 80) 52 else 32,
                    )
                }
            }
            if (moonLight >= .97) {
                out += Hint(SKY, tr("Vollmond", "Full moon"), if (clear) tr("Klarer Himmel", "Clear sky") else tr("Hinter Wolken", "Behind clouds"), if (clear) 34 else 12)
            }
        }
        val sunset = w.day(today)?.sunset
        if (sunset != null && now.isAfter(sunset.minusMinutes(150)) && now.isBefore(sunset.minusMinutes(10))) {
            val h = w.hours.firstOrNull { it.time.hour == sunset.hour && it.time.toLocalDate() == today }
            if (h != null && h.cloud in 15..70 && !Weather.isRain(h.code)) {
                out += Hint(SKY, tr("Sonnenuntergang ${hm(sunset)}", "Sunset at ${hm(sunset)}"), tr("Gute Chancen auf Farben", "Good chance of a colorful sky"), 26)
            }
        }
    }

    private fun hm(t: LocalDateTime) = "%02d:%02d".format(t.hour, t.minute)
}

/**
 * The greeting: plain and personal. Special days win; otherwise the time of
 * day, with a few quiet variations so it does not repeat every time.
 */
object Greeter {
    class Greeting(val key: String, val title: String)

    private val ORDINAL = listOf("first", "second", "third", "fourth")

    /** [germany]: Advent Sundays and German public holidays get their own greeting. */
    fun pick(now: LocalDateTime, w: Weather?, name: String, state: String?, recent: List<String>, germany: Boolean = true): Greeting {
        val n = if (name.isBlank()) "" else ", ${name.trim()}"
        val d = now.toLocalDate()
        val h = now.hour
        val dow = d.dayOfWeek

        when {
            d.monthValue == 1 && d.dayOfMonth == 1 -> return Greeting("ny", tr("Frohes neues Jahr$n.", "Happy New Year$n."))
            d.monthValue == 12 && d.dayOfMonth == 31 && h >= 17 -> return Greeting("nye", tr("Guten Rutsch$n.", "Happy New Year's Eve$n."))
            d.monthValue == 12 && d.dayOfMonth == 24 && h >= 14 -> return Greeting("xmas", tr("Frohe Weihnachten$n.", "Merry Christmas$n."))
            d.monthValue == 12 && d.dayOfMonth in 25..26 -> return Greeting("xmas2", tr("Schöne Weihnachten$n.", "Merry Christmas$n."))
        }
        if (germany) {
            Briefing.advent(d)?.let { if (h in 6..20) return Greeting("adv", tr("Schönen $it. Advent$n.", "Happy ${ORDINAL[it - 1]} Sunday of Advent$n.")) }
            Holidays.on(d, state)?.let { if (h in 7..20) return Greeting("hol", tr("Schönen Feiertag$n.", "Enjoy the holiday$n.")) }
        }

        val pool = mutableListOf<String>()
        if (Lang.de) {
            when (h) {
                in 5..10 -> pool += listOf("Guten Morgen#.", "Guten Morgen#.", "Schönen Morgen#.")
                in 11..17 -> pool += listOf("Guten Tag#.", "Hallo#.", "Willkommen#.")
                in 18..22 -> {
                    pool += listOf("Guten Abend#.", "Guten Abend#.", "Schönen Abend#.")
                    if (dow == DayOfWeek.FRIDAY) pool += "Schönen Freitagabend#."
                    if (dow == DayOfWeek.SATURDAY) pool += "Schönen Samstagabend#."
                    if (dow == DayOfWeek.SUNDAY) pool += "Schönen Sonntagabend#."
                }
                else -> pool += listOf("Gute Nacht#.", "Guten Abend#.")
            }
        } else {
            when (h) {
                in 5..10 -> pool += listOf("Good morning#.", "Good morning#.", "Morning#.")
                in 11..17 -> pool += listOf(if (h < 12) "Good morning#." else "Good afternoon#.", "Hello#.", "Welcome#.")
                in 18..22 -> {
                    pool += listOf("Good evening#.", "Good evening#.", "Hello#.")
                    if (dow == DayOfWeek.FRIDAY) pool += "Happy Friday#."
                    if (dow == DayOfWeek.SATURDAY) pool += "Happy Saturday#."
                    if (dow == DayOfWeek.SUNDAY) pool += "Happy Sunday#."
                }
                else -> pool += listOf("Good evening#.", "Hello#.")
            }
        }
        if (w != null) {
            val c = w.now.code
            when {
                Weather.isSnow(c) -> pool += tr("Es schneit#.", "It's snowing#.")
                c <= 1 && !w.now.isDay && h !in 5..10 -> pool += tr("Klare Nacht#.", "Clear night#.")
            }
        }
        val fresh = pool.filter { it !in recent }.ifEmpty { pool }
        val key = fresh[Random.nextInt(fresh.size)]
        return Greeting(key, key.replace("#", n))
    }
}
