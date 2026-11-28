package app.lumen.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class WeatherParseTest {

    /** A trimmed Open-Meteo answer: two hours, one day. */
    private val json = """
        {
          "current": {"temperature_2m": 4.2, "apparent_temperature": 1.1, "weather_code": 61, "is_day": 0, "wind_speed_10m": 12.0},
          "hourly": {
            "time": ["2026-11-28T08:00", "2026-11-28T09:00"],
            "temperature_2m": [3.9, 4.4],
            "apparent_temperature": [0.8, 1.5],
            "precipitation_probability": [70, 55],
            "precipitation": [0.4, 0.1],
            "weather_code": [61, 3],
            "wind_gusts_10m": [35.0, 41.5],
            "uv_index": [0.1, 0.3],
            "cloud_cover": [100, 88]
          },
          "daily": {
            "time": ["2026-11-28"],
            "weather_code": [61],
            "temperature_2m_max": [6.0],
            "temperature_2m_min": [1.0],
            "apparent_temperature_max": [3.5],
            "apparent_temperature_min": [-2.0],
            "precipitation_probability_max": [80],
            "precipitation_sum": [3.2],
            "sunrise": ["2026-11-28T08:05"],
            "sunset": [null],
            "uv_index_max": [0.9],
            "wind_gusts_10m_max": [52.0],
            "daylight_duration": [29000.0]
          }
        }
    """.trimIndent()

    @Test
    fun parsesCurrentHourlyAndDaily() {
        val w = Weather.parse(json)
        assertNotNull(w)
        w!!
        assertEquals(4.2, w.now.temp, 1e-9)
        assertEquals(61, w.now.code)
        assertFalse(w.now.isDay)
        assertEquals(2, w.hours.size)
        assertEquals(LocalDateTime.parse("2026-11-28T09:00"), w.hours[1].time)
        assertEquals(55, w.hours[1].pop)
        assertEquals(41.5, w.hours[1].gust, 1e-9)
        val d = w.day(LocalDate.parse("2026-11-28"))!!
        assertEquals(6.0, d.max, 1e-9)
        assertEquals(LocalDateTime.parse("2026-11-28T08:05"), d.sunrise)
        assertNull(d.sunset)   // missing values stay missing
    }

    @Test
    fun brokenAnswerGivesNull() {
        assertNull(Weather.parse("<html>Bad gateway</html>"))
        assertNull(Weather.parse("""{"current": {}}"""))
    }

    @Test
    fun describesCodesInGerman() {
        Lang.mode = Language.DE
        try {
            assertEquals("Klar", Weather.describe(0, isDay = false))
            assertEquals("Gewitter mit Hagel", Weather.describe(99))
            assertEquals("-3°", Weather.deg(-2.6))
        } finally {
            Lang.mode = Language.AUTO
        }
    }

    @Test
    fun describesCodesInEnglishAndUsesLocalUnits() {
        Lang.mode = Language.EN
        try {
            assertEquals("Clear", Weather.describe(0, isDay = false))
            assertEquals("Thunderstorm with hail", Weather.describe(99))
            Units.country = "US"
            assertEquals("68°", Weather.deg(20.0))
            assertEquals("31 mph", Units.speed(50.0))
            Units.country = "GB"   // Celsius, but miles on the roads
            assertEquals("20°", Weather.deg(20.0))
            assertEquals("31 mph", Units.speed(50.0))
            Units.country = "DE"
            assertEquals("50 km/h", Units.speed(50.0))
        } finally {
            Lang.mode = Language.AUTO
            Units.country = ""
        }
    }
}
