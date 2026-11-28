package app.lumen.launcher

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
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
            Holiday(LocalDate.of(year, 1, 1), "Neujahr"),
            Holiday(e.minusDays(2), "Karfreitag"),
            Holiday(e.plusDays(1), "Ostermontag"),
            Holiday(LocalDate.of(year, 5, 1), "Tag der Arbeit"),
            Holiday(e.plusDays(39), "Christi Himmelfahrt"),
            Holiday(e.plusDays(50), "Pfingstmontag"),
            Holiday(LocalDate.of(year, 10, 3), "Tag der Deutschen Einheit"),
            Holiday(LocalDate.of(year, 12, 25), "1. Weihnachtstag"),
            Holiday(LocalDate.of(year, 12, 26), "2. Weihnachtstag"),
        )
        if (st != null) {
            if (st in setOf("BW", "BY", "ST")) list += Holiday(LocalDate.of(year, 1, 6), "Heilige Drei Könige")
            if (st in setOf("BE", "MV")) list += Holiday(LocalDate.of(year, 3, 8), "Frauentag")
            if (st in setOf("BW", "BY", "HE", "NW", "RP", "SL")) list += Holiday(e.plusDays(60), "Fronleichnam")
            // Bavaria: in the mostly Catholic communities, which is most of the state
            if (st == "SL" || st == "BY") list += Holiday(LocalDate.of(year, 8, 15), "Mariä Himmelfahrt")
            if (st == "TH") list += Holiday(LocalDate.of(year, 9, 20), "Weltkindertag")
            if (st in setOf("BB", "HB", "HH", "MV", "NI", "SN", "ST", "SH", "TH")) list += Holiday(LocalDate.of(year, 10, 31), "Reformationstag")
            if (st in setOf("BW", "BY", "NW", "RP", "SL")) list += Holiday(LocalDate.of(year, 11, 1), "Allerheiligen")
            if (st == "SN") list += Holiday(LocalDate.of(year, 11, 23).with(TemporalAdjusters.previous(DayOfWeek.WEDNESDAY)), "Buß- und Bettag")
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

    fun build(now: LocalDateTime, w: Weather?, state: String?, moonLight: Double): List<Hint> {
        val out = mutableListOf<Hint>()
        val today = now.toLocalDate()
        val tomorrowMode = now.hour >= 18
        val day = if (tomorrowMode) today.plusDays(1) else today
        val pre = if (tomorrowMode) "Morgen" else "Heute"

        if (w != null) weather(out, now, w, day, pre, tomorrowMode)
        errands(out, now, state)
        calendar(out, now)
        if (w != null) sky(out, now, w, moonLight)

        if (out.isEmpty() && w != null) {
            val d = w.day(day)
            if (d != null && d.max in 15.0..25.0 && d.pop < 30) {
                out += Hint("Wetter", "${Weather.describe(d.code)}, bis ${Weather.deg(d.max)}", "", 20)
            } else if (d?.sunrise != null && d.sunset != null) {
                val mins = (d.daylight / 60).roundToInt()
                out += Hint("Himmel", "${mins / 60} Std. ${mins % 60} Min. Tageslicht", "Sonne ${hm(d.sunrise)} bis ${hm(d.sunset)}", 10)
            }
        }
        return out.sortedByDescending { it.score }.take(3)
    }

    private fun weather(out: MutableList<Hint>, now: LocalDateTime, w: Weather, day: LocalDate, pre: String, tomorrowMode: Boolean) {
        val from = if (tomorrowMode) 6 else maxOf(now.hour, 6)
        val window = w.hours.filter { it.time.toLocalDate() == day && it.time.hour in from..22 }
        if (window.isEmpty()) return
        val d = w.day(day)
        val when_ = if (tomorrowMode) "Morgen " else ""

        // severe weather first
        window.firstOrNull { Weather.isStorm(it.code) }?.let {
            out += Hint("Unwetter", "${when_}Gewitter ab ${it.time.hour} Uhr", "Fenster schließen", 88)
        }
        val gust = window.maxOf { it.gust }
        if (gust >= 65) out += Hint("Unwetter", "${when_}Sturmböen bis ${gust.roundToInt()} km/h", "Lose Gegenstände draußen sichern", 84)
        else if (gust >= 45) out += Hint("Wetter", "${when_}Böen bis ${gust.roundToInt()} km/h", "", 38)

        // precipitation
        val snowy = window.filter { Weather.isSnow(it.code) }
        if (snowy.isNotEmpty()) {
            out += Hint("Wetter", "${when_}Schnee ab ${snowy.first().time.hour} Uhr", "Glatte Wege möglich", 82)
        }
        // rain only: a snowy hour with a lot of precipitation is not "Regen"
        val wet = window.filter { !Weather.isSnow(it.code) && (Weather.isRain(it.code) || it.precip >= .3) && it.pop >= 45 }
        if (wet.isNotEmpty() && snowy.size < wet.size) {
            val raining = !tomorrowMode && Weather.isRain(w.now.code)
            val maxPop = wet.maxOf { it.pop }
            out += when {
                raining -> {
                    val dry = window.firstOrNull { it.time.isAfter(now) && it.pop < 30 && !Weather.isRain(it.code) }
                    Hint("Wetter", "Es regnet", if (dry != null) "Trocken ab etwa ${dry.time.hour} Uhr" else "Bis in den Abend", 80)
                }
                wet.size > window.size * .6 -> Hint("Wetter", "$pre Regen über den Tag", "$maxPop % Wahrscheinlichkeit", 80)
                !tomorrowMode && wet.first().time.hour <= now.hour + 1 -> Hint("Wetter", "Regen in der nächsten Stunde", "$maxPop % Wahrscheinlichkeit", 80)
                else -> Hint("Wetter", "${when_}Regen ab ${wet.first().time.hour} Uhr", "$maxPop % Wahrscheinlichkeit", 80)
            }
        }

        // frost on wet roads
        val morning = window.filter { it.time.hour in 6..10 }
        val minMorning = morning.minOfOrNull { it.temp } ?: 99.0
        if (minMorning <= .5 && (wet.isNotEmpty() || snowy.isNotEmpty() || (d?.precip ?: 0.0) > .2)) {
            out += Hint("Wetter", if (tomorrowMode) "Morgen früh Glätte" else "Glätte am Morgen", "Frost auf nassen Straßen", 78)
        }

        // temperature, by how it feels
        val feelsMin = window.minOf { it.feels }
        val feelsMax = window.maxOf { it.feels }
        val max = d?.max ?: window.maxOf { it.temp }
        when {
            max <= 0 -> out += Hint("Wetter", "${when_}Dauerfrost", "Höchstens ${Weather.deg(max)}", 70)
            feelsMin <= 2 -> {
                val cold = window.minByOrNull { it.feels }!!
                val title = when {
                    !tomorrowMode && cold.time.hour < 11 -> "Kalt am Morgen"
                    !tomorrowMode && cold.time.hour >= 18 -> "Kalt am Abend"
                    !tomorrowMode -> "Kalt"
                    cold.time.hour < 11 -> "Morgen früh kalt"
                    cold.time.hour >= 18 -> "Morgen Abend kalt"
                    else -> "Morgen kalt"
                }
                out += Hint("Wetter", title, "Gefühlt ${Weather.deg(feelsMin)}", 62)
            }
            feelsMax < 12 -> out += Hint("Wetter", if (tomorrowMode) "Morgen kühl" else "Kühl", "Höchstens ${Weather.deg(max)}", 34)
        }
        if (max >= 30) {
            out += Hint("Wetter", "${when_}Hitze", "Bis ${Weather.deg(max)}", 66)
        } else if (max >= 25 && wet.isEmpty() && window.map { it.cloud }.average() < 50) {
            out += Hint("Wetter", "${when_}Badewetter", "Bis ${Weather.deg(max)} und Sonne", 50)
        }
        if ((d?.uv ?: 0.0) >= 6) {
            out += Hint("Wetter", "${when_}UV-Index ${d!!.uv.roundToInt()}", "Sonnenschutz zur Mittagszeit", 44)
        }
        if (morning.any { it.code == 45 || it.code == 48 } && (tomorrowMode || now.hour <= 10)) {
            out += Hint("Wetter", if (tomorrowMode) "Morgen früh Nebel" else "Nebel am Morgen", "Eingeschränkte Sicht", 42)
        }
    }

    /** Shops close on Sundays and public holidays in Germany. */
    private fun errands(out: MutableList<Hint>, now: LocalDateTime, state: String?) {
        val today = now.toLocalDate()
        fun closed(d: LocalDate) = d.dayOfWeek == DayOfWeek.SUNDAY || Holidays.on(d, state) != null
        val holidayToday = Holidays.on(today, state)
        // Christmas Eve and New Year's Eve close early, but not when they fall on a Sunday (closed anyway)
        if (today.monthValue == 12 && today.dayOfMonth in setOf(24, 31) && today.dayOfWeek != DayOfWeek.SUNDAY && now.hour < 14) {
            out += Hint("Einkauf", "Läden schließen früh", "Meist um 14 Uhr", 72)
        }
        if (holidayToday != null) {
            out += Hint("Feiertag", holidayToday.name, "Die meisten Läden sind geschlossen", 30)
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
                "Die nächsten $n Tage geschlossen" + if (names.isNotEmpty()) " (${names.joinToString(", ")})" else ""
            }
            tomorrowHoliday != null -> "Morgen ist ${tomorrowHoliday.name}"
            else -> "Morgen ist Sonntag"
        }
        out += Hint("Einkauf", "Heute einkaufen", detail, if (n >= 2 || tomorrowHoliday != null) 76 else 60)
    }

    private fun calendar(out: MutableList<Hint>, now: LocalDateTime) {
        val tomorrow = now.toLocalDate().plusDays(1)
        val spring = LocalDate.of(tomorrow.year, 3, 31).with(TemporalAdjusters.lastInMonth(DayOfWeek.SUNDAY))
        val autumn = LocalDate.of(tomorrow.year, 10, 31).with(TemporalAdjusters.lastInMonth(DayOfWeek.SUNDAY))
        if (tomorrow == spring) out += Hint("Kalender", "Zeitumstellung heute Nacht", "Uhren eine Stunde vor", 58)
        if (tomorrow == autumn) out += Hint("Kalender", "Zeitumstellung heute Nacht", "Uhren eine Stunde zurück", 58)
    }

    fun advent(d: LocalDate): Int? {
        if (d.dayOfWeek != DayOfWeek.SUNDAY) return null
        val fourth = LocalDate.of(d.year, 12, 25).with(TemporalAdjusters.previous(DayOfWeek.SUNDAY))
        val weeks = ChronoUnit.WEEKS.between(d, fourth)
        return if (weeks in 0..3) (4 - weeks).toInt() else null
    }

    private val SHOWERS = listOf(
        Triple(LocalDate.of(2000, 1, 3), "Quadrantiden", 80),
        Triple(LocalDate.of(2000, 4, 22), "Lyriden", 18),
        Triple(LocalDate.of(2000, 8, 12), "Perseiden", 100),
        Triple(LocalDate.of(2000, 10, 21), "Orioniden", 20),
        Triple(LocalDate.of(2000, 11, 17), "Leoniden", 15),
        Triple(LocalDate.of(2000, 12, 14), "Geminiden", 120),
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
            for ((date, name, rate) in SHOWERS) {
                val peak = date.withYear(evening.year)
                if (kotlin.math.abs(ChronoUnit.DAYS.between(peak, evening)) <= 1 && clear) {
                    out += Hint("Himmel", "$name heute Nacht", "Bis zu $rate Sternschnuppen pro Stunde, klarer Himmel", if (rate >= 80) 52 else 32)
                }
            }
            if (moonLight >= .97) {
                out += Hint("Himmel", "Vollmond", if (clear) "Klarer Himmel" else "Hinter Wolken", if (clear) 34 else 12)
            }
        }
        val sunset = w.day(today)?.sunset
        if (sunset != null && now.isAfter(sunset.minusMinutes(150)) && now.isBefore(sunset.minusMinutes(10))) {
            val h = w.hours.firstOrNull { it.time.hour == sunset.hour && it.time.toLocalDate() == today }
            if (h != null && h.cloud in 15..70 && !Weather.isRain(h.code)) {
                out += Hint("Himmel", "Sonnenuntergang ${hm(sunset)}", "Gute Chancen auf Farben", 26)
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

    fun pick(now: LocalDateTime, w: Weather?, name: String, state: String?, recent: List<String>): Greeting {
        val n = if (name.isBlank()) "" else ", ${name.trim()}"
        val d = now.toLocalDate()
        val h = now.hour
        val dow = d.dayOfWeek

        when {
            d.monthValue == 1 && d.dayOfMonth == 1 -> return Greeting("ny", "Frohes neues Jahr$n.")
            d.monthValue == 12 && d.dayOfMonth == 31 && h >= 17 -> return Greeting("nye", "Guten Rutsch$n.")
            d.monthValue == 12 && d.dayOfMonth == 24 && h >= 14 -> return Greeting("xmas", "Frohe Weihnachten$n.")
            d.monthValue == 12 && d.dayOfMonth in 25..26 -> return Greeting("xmas2", "Schöne Weihnachten$n.")
        }
        Briefing.advent(d)?.let { if (h in 6..20) return Greeting("adv", "Schönen $it. Advent$n.") }
        Holidays.on(d, state)?.let { if (h in 7..20) return Greeting("hol", "Schönen Feiertag$n.") }

        val pool = mutableListOf<String>()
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
        if (w != null) {
            val c = w.now.code
            when {
                Weather.isSnow(c) -> pool += "Es schneit#."
                c <= 1 && !w.now.isDay && h !in 5..10 -> pool += "Klare Nacht#."
            }
        }
        val fresh = pool.filter { it !in recent }.ifEmpty { pool }
        val key = fresh[Random.nextInt(fresh.size)]
        return Greeting(key, key.replace("#", n))
    }
}
