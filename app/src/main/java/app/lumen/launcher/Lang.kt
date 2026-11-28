package app.lumen.launcher

import android.text.format.DateFormat
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAccessor
import java.util.Locale
import kotlin.math.roundToInt

/** The languages Lumen speaks. AUTO follows the system: German on devices set to German, English everywhere else. */
enum class Language { AUTO, DE, EN }

object Lang {
    /** From the Lumen settings; set before any view is built. */
    @Volatile var mode = Language.AUTO

    /** True while Lumen speaks German. */
    val de: Boolean
        get() = when (mode) {
            Language.DE -> true
            Language.EN -> false
            Language.AUTO -> Locale.getDefault().language == "de"
        }

    /** Locale for day and month names in the language of the texts; regional variants (de-AT, en-GB) are kept. */
    val locale: Locale
        get() {
            val sys = Locale.getDefault()
            return if (de) sys.takeIf { it.language == "de" } ?: Locale.GERMANY
            else sys.takeIf { it.language == "en" } ?: Locale.US
        }

    /** "Samstag, 28. November" or "Saturday, November 28", the way the language writes it. */
    fun dateLine(t: TemporalAccessor): String {
        val loc = locale
        return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(loc, "EEEEMMMMd"), loc).format(t)
    }

    /** A full hour in running text: "14 Uhr" or "14:00". */
    fun hour(h: Int) = if (de) "$h Uhr" else "$h:00"
}

/** The German or the English text, whichever Lumen speaks right now. */
fun tr(de: String, en: String) = if (Lang.de) de else en

/**
 * Temperatures and wind the way people read them at the weather place:
 * Fahrenheit in the US and a few other places, mph where the roads use miles.
 * Lumen computes in °C and km/h; this only changes what is shown.
 */
object Units {
    /** ISO code of the weather place's country, empty if unknown. */
    @Volatile var country = ""

    private val FAHRENHEIT = setOf("US", "PR", "GU", "VI", "AS", "MP", "UM", "LR", "BS", "BZ", "KY", "PW", "FM", "MH")
    private val MPH = FAHRENHEIT + setOf("GB", "IM", "JE", "GG")

    fun deg(celsius: Double): String {
        val v = if (country.uppercase() in FAHRENHEIT) celsius * 9 / 5 + 32 else celsius
        return "${v.roundToInt()}°"
    }

    fun speed(kmh: Double): String =
        if (country.uppercase() in MPH) "${(kmh / 1.609344).roundToInt()} mph" else "${kmh.roundToInt()} km/h"
}
