package app.lumen.launcher

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/** Sun and moon from the real clock (UTC based, so the device time zone never matters). */
object Sky {
    private const val J2000_UNIX_DAYS = 10957.5          // 2000-01-01 12:00 UTC in days since 1970
    private const val NEW_MOON_MS = 947182440000L       // 2000-01-06 18:14 UTC
    private const val SYNODIC = 29.530588853

    class Sun(val elevationDeg: Double, val hourAngleDeg: Double)

    fun sun(ms: Long, lat: Double, lon: Double): Sun {
        val d = ms / 86_400_000.0 - J2000_UNIX_DAYS
        val g = Math.toRadians(357.529 + 0.98560028 * d)
        val q = 280.459 + 0.98564736 * d
        val l = Math.toRadians(q + 1.915 * sin(g) + 0.020 * sin(2 * g))
        val e = Math.toRadians(23.439 - 0.00000036 * d)
        val ra = atan2(cos(e) * sin(l), cos(l))
        val dec = asin(sin(e) * sin(l))
        val gmstHours = 18.697374558 + 24.06570982441908 * d
        val lst = Math.toRadians(gmstHours * 15.0 + lon)
        var h = Math.toDegrees(lst - ra) % 360.0
        if (h > 180) h -= 360.0
        if (h < -180) h += 360.0
        val la = Math.toRadians(lat)
        val hr = Math.toRadians(h)
        val elev = asin(sin(la) * sin(dec) + cos(la) * cos(dec) * cos(hr))
        return Sun(Math.toDegrees(elev), h)
    }

    /** 0 = new moon, PI = full moon, 2 PI = new again. */
    fun moonPhase(ms: Long): Double {
        val days = (ms - NEW_MOON_MS) / 86_400_000.0
        val f = ((days / SYNODIC) % 1.0 + 1.0) % 1.0
        return f * 2 * PI
    }

    /** Illuminated fraction 0..1. */
    fun moonLight(ms: Long): Double = (1 - cos(moonPhase(ms))) / 2
}
