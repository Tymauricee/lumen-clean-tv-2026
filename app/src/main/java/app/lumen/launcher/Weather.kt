package app.lumen.launcher

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class Weather(
    val now: Now,
    val hours: List<Hour>,
    val days: List<Day>,
) {
    class Now(val temp: Double, val feels: Double, val code: Int, val isDay: Boolean, val wind: Double)
    class Hour(
        val time: LocalDateTime, val temp: Double, val feels: Double, val pop: Int, val precip: Double,
        val code: Int, val gust: Double, val uv: Double, val cloud: Int,
    )
    class Day(
        val date: LocalDate, val code: Int, val max: Double, val min: Double, val feelsMax: Double, val feelsMin: Double,
        val pop: Int, val precip: Double, val sunrise: LocalDateTime?, val sunset: LocalDateTime?, val uv: Double, val gust: Double,
        val daylight: Double,
    )

    fun day(d: LocalDate) = days.firstOrNull { it.date == d }

    companion object {
        fun parse(json: String): Weather? = runCatching {
            val o = JSONObject(json)
            val c = o.getJSONObject("current")
            val now = Now(
                c.getDouble("temperature_2m"), c.getDouble("apparent_temperature"), c.getInt("weather_code"),
                c.optInt("is_day", 1) == 1, c.optDouble("wind_speed_10m", 0.0),
            )
            val h = o.getJSONObject("hourly")
            val ht = h.getJSONArray("time")
            val hours = (0 until ht.length()).map { i ->
                Hour(
                    LocalDateTime.parse(ht.getString(i)),
                    h.getJSONArray("temperature_2m").optDouble(i, 0.0),
                    h.getJSONArray("apparent_temperature").optDouble(i, 0.0),
                    h.getJSONArray("precipitation_probability").optInt(i, 0),
                    h.getJSONArray("precipitation").optDouble(i, 0.0),
                    h.getJSONArray("weather_code").optInt(i, 0),
                    h.getJSONArray("wind_gusts_10m").optDouble(i, 0.0),
                    h.getJSONArray("uv_index").optDouble(i, 0.0),
                    h.getJSONArray("cloud_cover").optInt(i, 0),
                )
            }
            val d = o.getJSONObject("daily")
            val dt = d.getJSONArray("time")
            fun dtm(name: String, i: Int) = d.optJSONArray(name)?.optString(i)?.takeIf { it.isNotEmpty() && it != "null" }?.let { LocalDateTime.parse(it) }
            val days = (0 until dt.length()).map { i ->
                Day(
                    LocalDate.parse(dt.getString(i)),
                    d.getJSONArray("weather_code").optInt(i, 0),
                    d.getJSONArray("temperature_2m_max").optDouble(i, 0.0),
                    d.getJSONArray("temperature_2m_min").optDouble(i, 0.0),
                    d.getJSONArray("apparent_temperature_max").optDouble(i, 0.0),
                    d.getJSONArray("apparent_temperature_min").optDouble(i, 0.0),
                    d.getJSONArray("precipitation_probability_max").optInt(i, 0),
                    d.getJSONArray("precipitation_sum").optDouble(i, 0.0),
                    dtm("sunrise", i), dtm("sunset", i),
                    d.getJSONArray("uv_index_max").optDouble(i, 0.0),
                    d.getJSONArray("wind_gusts_10m_max").optDouble(i, 0.0),
                    d.getJSONArray("daylight_duration").optDouble(i, 0.0),
                )
            }
            Weather(now, hours, days)
        }.onFailure { Log.w("Lumen", "weather parse", it) }.getOrNull()

        fun describe(code: Int, isDay: Boolean = true): String = when (code) {
            0 -> if (isDay) tr("Sonnig", "Sunny") else tr("Klar", "Clear")
            1 -> if (isDay) tr("Heiter", "Mostly sunny") else tr("Überwiegend klar", "Mostly clear")
            2 -> tr("Teils bewölkt", "Partly cloudy")
            3 -> tr("Bedeckt", "Overcast")
            45 -> tr("Nebel", "Fog")
            48 -> tr("Reifnebel", "Freezing fog")
            51 -> tr("Leichter Niesel", "Light drizzle")
            53 -> tr("Niesel", "Drizzle")
            55 -> tr("Starker Niesel", "Heavy drizzle")
            56, 57 -> tr("Gefrierender Niesel", "Freezing drizzle")
            61 -> tr("Leichter Regen", "Light rain")
            63 -> tr("Regen", "Rain")
            65 -> tr("Starker Regen", "Heavy rain")
            66, 67 -> tr("Gefrierender Regen", "Freezing rain")
            71 -> tr("Leichter Schnee", "Light snow")
            73 -> tr("Schnee", "Snow")
            75 -> tr("Starker Schnee", "Heavy snow")
            77 -> tr("Schneegriesel", "Snow grains")
            80, 81 -> tr("Regenschauer", "Rain showers")
            82 -> tr("Heftige Schauer", "Heavy showers")
            85, 86 -> tr("Schneeschauer", "Snow showers")
            95 -> tr("Gewitter", "Thunderstorm")
            96, 99 -> tr("Gewitter mit Hagel", "Thunderstorm with hail")
            else -> tr("Wechselhaft", "Changeable")
        }

        fun isRain(code: Int) = code in 51..67 || code in 80..82
        fun isSnow(code: Int) = code in 71..77 || code in 85..86
        fun isStorm(code: Int) = code >= 95
        /** In °C or °F, the way people read it at the weather place. */
        fun deg(v: Double) = Units.deg(v)
    }
}

/**
 * Finds out where the projector is (device location, or a place typed into
 * the settings) and keeps a fresh forecast from Open-Meteo (free, no account).
 * Coordinates are rounded to about 5 km before they leave the device.
 */
class WeatherRepo(private val context: Context, private val prefs: Prefs) {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<(Weather?) -> Unit>()
    private var cached: Weather? = null
    private var cachedJson = ""
    @Volatile private var busy = false
    /** A forced refresh arrived while another was running. */
    @Volatile private var again = false

    val place: String get() = prefs.placeName
    val state: String get() = prefs.placeState
    val hasLocation: Boolean get() = !prefs.placeLat.isNaN()

    /** The weather place is in Germany: its public holidays and Sunday shop hours apply. */
    val inGermany: Boolean
        get() {
            val c = prefs.placeCountry
            if (c.isNotEmpty()) return c.equals("DE", ignoreCase = true)
            // not known yet (data from an older version, or no place at all): a German state, or a German Lumen
            return Holidays.stateCode(prefs.placeState) != null || Lang.de
        }

    fun current(): Weather? {
        val json = prefs.weatherJson
        if (json.isEmpty()) return null
        if (json != cachedJson) {
            cachedJson = json
            cached = Weather.parse(json)
        }
        return cached
    }

    fun listen(l: (Weather?) -> Unit) { listeners += l }

    enum class Lookup { FOUND, NOT_FOUND, OFFLINE }

    /** Looks a typed place up and, if found, makes it the weather place right away. Answers on the main thread. */
    /** Only checks the place: nothing is stored until the user saves it (cancelling leaves no trace). */
    fun findPlace(name: String, answer: (Lookup) -> Unit) {
        io.execute {
            val r = try {
                if (lookup(name) != null) Lookup.FOUND else Lookup.NOT_FOUND
            } catch (e: Exception) {
                Log.w("Lumen", "place lookup failed: ${e.message}")
                Lookup.OFFLINE
            }
            main.post { answer(r) }
        }
    }

    fun shutdown() {
        listeners.clear()
        io.shutdownNow()
    }

    /** Fetch if the forecast is older than 30 minutes (or [force]). */
    fun refresh(force: Boolean = false) {
        if (busy) {
            if (force) again = true   // e.g. a new place while the old one is still loading: fetch again right after
            return
        }
        if (!force && System.currentTimeMillis() - prefs.weatherAt < 30 * 60_000L && current() != null) return
        busy = true
        io.execute {
            try {
                locate()
                val lat = prefs.placeLat
                val lon = prefs.placeLon
                if (!lat.isNaN()) {
                    val json = get(forecastUrl(lat, lon))
                    if (Weather.parse(json) != null) {
                        prefs.weatherJson = json
                        prefs.weatherAt = System.currentTimeMillis()
                    }
                }
            } catch (e: Exception) {
                Log.w("Lumen", "weather refresh failed: ${e.message}")
            } finally {
                busy = false
                main.post {
                    val w = current()
                    listeners.forEach { it(w) }
                    if (again) {
                        again = false
                        refresh(force = true)
                    }
                }
            }
        }
    }

    /** A manual place always wins; otherwise the device location. */
    private fun locate() {
        val city = prefs.city
        if (city.isNotEmpty()) {
            // a place stored before Lumen kept the country is looked up once more
            if (prefs.placeQuery.equals(city, true) && !prefs.placeLat.isNaN() && prefs.placeCountry.isNotEmpty()) return
            geocode(city)
            return
        }
        val loc = deviceLocation()
        if (loc == null) {
            // no device location: a place typed in earlier must not stay on as if it were "automatic"
            if (prefs.placeQuery.isNotEmpty()) forget()
            return
        }
        val moved = prefs.placeLat.isNaN() || prefs.placeQuery.isNotEmpty() ||
            kotlin.math.abs(loc.latitude - prefs.placeLat) > .05 || kotlin.math.abs(loc.longitude - prefs.placeLon) > .05
        if (!moved && prefs.placeName.isNotEmpty() && prefs.placeCountry.isNotEmpty()) return
        var name = ""
        var state = ""
        var country = ""
        if (Geocoder.isPresent()) {
            runCatching {
                @Suppress("DEPRECATION")
                Geocoder(context, Lang.locale).getFromLocation(loc.latitude, loc.longitude, 1)?.firstOrNull()?.let {
                    name = it.locality ?: it.subAdminArea ?: ""
                    state = it.adminArea ?: ""
                    country = it.countryCode ?: ""
                }
            }
        }
        store(loc.latitude, loc.longitude, name, state, country)
        prefs.placeQuery = ""
    }

    /** @return true if Open-Meteo knows the place; it is stored as the weather place then. */
    private class Found(val query: String, val lat: Double, val lon: Double, val name: String, val state: String, val country: String)

    /** The last successful check, so saving a place does not ask Open-Meteo twice. */
    @Volatile private var lastFound: Found? = null

    private fun lookup(city: String): Found? {
        lastFound?.takeIf { it.query.equals(city, true) }?.let { return it }
        val url = "https://geocoding-api.open-meteo.com/v1/search?count=1&format=json&language=" + (if (Lang.de) "de" else "en") +
            "&name=" + URLEncoder.encode(city, "UTF-8")
        val r = JSONObject(get(url)).optJSONArray("results")?.optJSONObject(0) ?: return null
        return Found(
            city, r.getDouble("latitude"), r.getDouble("longitude"),
            r.optString("name", city), r.optString("admin1", ""), r.optString("country_code", ""),
        )
            .also { lastFound = it }
    }

    /** @return true if Open-Meteo knows the place; it becomes the weather place then. */
    private fun geocode(city: String): Boolean {
        val f = lookup(city) ?: return false
        store(f.lat, f.lon, f.name, f.state, f.country)
        prefs.placeQuery = city
        return true
    }

    private fun forget() {
        prefs.placeLat = Double.NaN
        prefs.placeLon = Double.NaN
        prefs.placeName = ""
        prefs.placeState = ""
        prefs.placeCountry = ""
        Units.country = ""
        prefs.placeQuery = ""
        prefs.weatherJson = ""
    }

    private fun store(lat: Double, lon: Double, name: String, state: String, country: String) {
        prefs.placeLat = (lat * 20).roundToInt() / 20.0
        prefs.placeLon = (lon * 20).roundToInt() / 20.0
        prefs.placeName = name
        prefs.placeState = state
        prefs.placeCountry = country
        Units.country = country
    }

    @SuppressLint("MissingPermission")
    private fun deviceLocation(): Location? {
        val ok = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!ok) return null
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        return listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER, LocationManager.GPS_PROVIDER)
            .mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    }

    private fun forecastUrl(lat: Double, lon: Double) = String.format(
        Locale.US,
        "https://api.open-meteo.com/v1/forecast?latitude=%.2f&longitude=%.2f" +
            "&current=temperature_2m,apparent_temperature,weather_code,is_day,wind_speed_10m" +
            "&hourly=temperature_2m,apparent_temperature,precipitation_probability,precipitation,weather_code,wind_gusts_10m,uv_index,cloud_cover" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min,apparent_temperature_max,apparent_temperature_min," +
            "precipitation_probability_max,precipitation_sum,sunrise,sunset,uv_index_max,wind_gusts_10m_max,daylight_duration" +
            // times in the projector's own zone, so they line up with its clock even for a place far away
            "&timezone=%s&forecast_days=3",
        lat, lon, URLEncoder.encode(TimeZone.getDefault().id, "UTF-8"),
    )

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 12000
        c.setRequestProperty("User-Agent", "Lumen-Launcher")
        try {
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
