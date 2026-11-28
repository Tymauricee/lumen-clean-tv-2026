package app.lumen.launcher

import android.content.Context

/** Live scenes. CLASSIC scenes share one shader and can cross-fade into each other. */
enum class Scene(private val de: String, private val en: String, val kind: Kind, val classicId: Int = 0) {
    SILK("Silk", "Silk", Kind.CLASSIC, 0),
    COSMOS("Kosmos", "Cosmos", Kind.CLASSIC, 1),
    DUSK("Tageszeit", "Time of day", Kind.CLASSIC, 2),
    AURORA("Polarlicht", "Aurora", Kind.AURORA),
    GALAXY("Galaxie", "Galaxy", Kind.GALAXY);

    val title: String get() = tr(de, en)

    enum class Kind { CLASSIC, AURORA, GALAXY }
}

/** Every setting Lumen keeps, in one place. */
class Prefs(context: Context) {
    private val p = context.getSharedPreferences("lumen", Context.MODE_PRIVATE)

    var homeScene: Scene
        get() = Scene.values().getOrElse(p.getInt("homeScene", 0)) { Scene.SILK }
        set(v) = p.edit().putInt("homeScene", v.ordinal).apply()

    /** AUTO follows the system language. */
    var language: Language
        get() = Language.values().firstOrNull { it.name == p.getString("language", null) } ?: Language.AUTO
        set(v) = p.edit().putString("language", v.name).apply()

    /** Minutes without input before the showcase starts. 0 = never. */
    var standbyMinutes: Int
        get() = p.getInt("standbyMinutes", 3)
        set(v) = p.edit().putInt("standbyMinutes", v).apply()

    var liveActs: Boolean
        get() = p.getBoolean("liveActs", true)
        set(v) = p.edit().putBoolean("liveActs", v).apply()

    var spaceClips: Boolean
        get() = p.getBoolean("spaceClips", true)
        set(v) = p.edit().putBoolean("spaceClips", v).apply()

    var ownClips: Boolean
        get() = p.getBoolean("ownClips", true)
        set(v) = p.edit().putBoolean("ownClips", v).apply()

    var sounds: Boolean
        get() = p.getBoolean("sounds", false)
        set(v) = p.edit().putBoolean("sounds", v).apply()

    var greeting: Boolean
        get() = p.getBoolean("greeting", true)
        set(v) = p.edit().putBoolean("greeting", v).apply()

    /** Shown in greetings. Empty = greet without a name. */
    var name: String
        get() = p.getString("name", "").orEmpty()
        set(v) = p.edit().putString("name", v.trim()).apply()

    /** Manual place for the weather. Empty = use the device location. */
    var city: String
        get() = p.getString("city", "").orEmpty()
        set(v) = p.edit().putString("city", v.trim()).apply()

    /** Apps the user hid from the rows (package names). */
    var hiddenApps: Set<String>
        get() = p.getString("hiddenApps", "")!!.split('|').filter { it.isNotEmpty() }.toSet()
        set(v) = p.edit().putString("hiddenApps", v.sorted().joinToString("|")).apply()

    // ---- caches, not shown in the settings

    var recentGreetings: List<String>
        get() = p.getString("recentGreetings", "")!!.split('|').filter { it.isNotEmpty() }
        set(v) = p.edit().putString("recentGreetings", v.takeLast(12).joinToString("|")).apply()

    var weatherJson: String
        get() = p.getString("weatherJson", "").orEmpty()
        set(v) = p.edit().putString("weatherJson", v).apply()

    var weatherAt: Long
        get() = p.getLong("weatherAt", 0L)
        set(v) = p.edit().putLong("weatherAt", v).apply()

    /** Last known place, rounded. lat/lon NaN = unknown. */
    var placeLat: Double
        get() = java.lang.Double.longBitsToDouble(p.getLong("placeLat", java.lang.Double.doubleToLongBits(Double.NaN)))
        set(v) = p.edit().putLong("placeLat", java.lang.Double.doubleToLongBits(v)).apply()

    var placeLon: Double
        get() = java.lang.Double.longBitsToDouble(p.getLong("placeLon", java.lang.Double.doubleToLongBits(Double.NaN)))
        set(v) = p.edit().putLong("placeLon", java.lang.Double.doubleToLongBits(v)).apply()

    var placeName: String
        get() = p.getString("placeName", "").orEmpty()
        set(v) = p.edit().putString("placeName", v).apply()

    /** The typed place the stored coordinates belong to; empty when they came from the device. */
    var placeQuery: String
        get() = p.getString("placeQuery", "").orEmpty()
        set(v) = p.edit().putString("placeQuery", v).apply()

    /** German state (Bundesland) for regional holidays, empty if unknown. */
    var placeState: String
        get() = p.getString("placeState", "").orEmpty()
        set(v) = p.edit().putString("placeState", v).apply()

    /** Country of the weather place as an ISO code (DE, US, ...), empty if unknown. */
    var placeCountry: String
        get() = p.getString("placeCountry", "").orEmpty()
        set(v) = p.edit().putString("placeCountry", v).apply()
}
