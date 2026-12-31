package vu.linh.weather

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import kotlin.concurrent.Volatile
import kotlin.reflect.KProperty

data class Forecast(
    val placeName: String,
    val fetchedAt: Instant,
    val weather: Weather,
) {
    /** The weather at [now]: as fetched while that is recent, then what was forecast for this hour. */
    fun weatherAt(now: Instant): Weather =
        (if (Duration.between(fetchedAt, now) < RECENT) weather else weather.forecastFor(now)).lightAt(now)

    /** Whether it still says anything about [now]. It reaches about two weeks ahead. */
    fun covers(now: Instant): Boolean = weather.daysFrom(now, 1).isNotEmpty()

    private companion object {
        val RECENT: Duration = Duration.ofHours(2)
    }
}

/**
 * [json] is Open-Meteo's answer, which must have parsed, and so must [usHours], those of [WeatherGov] in the United
 * States. [observed] is what a weather station sees, if any.
 */
data class FetchedForecast(
    val placeName: String,
    val json: String,
    val fetchedAt: Instant,
    val observed: Condition? = null,
    val usHours: String? = null,
)

data class Spot(
    val latitude: Double,
    val longitude: Double,
)

/** Where GPS found the phone, and when. */
data class SureSpot(
    val spot: Spot,
    val at: Instant,
)

/** What the app remembers: the places the person wants, and the last forecast fetched for each. */
class WeatherStore(
    context: Context,
) {
    private val preferences = context.getSharedPreferences("weather", Context.MODE_PRIVATE)

    /** Something that is saved as it is. */
    private inner class Saved<T>(
        private val read: () -> T,
        private val write: SharedPreferences.Editor.(T) -> Unit,
    ) {
        operator fun getValue(
            store: WeatherStore,
            property: KProperty<*>,
        ): T = read()

        operator fun setValue(
            store: WeatherStore,
            property: KProperty<*>,
            value: T,
        ) = preferences.edit().also { it.write(value) }.apply()
    }

    private fun flag(
        key: String,
        standard: Boolean = false,
    ) = Saved({ preferences.getBoolean(key, standard) }, { putBoolean(key, it) })

    private fun number(
        key: String,
        standard: Int,
    ) = Saved({ preferences.getInt(key, standard) }, { putInt(key, it) })

    private fun time(key: String) =
        Saved({ Instant.ofEpochMilli(preferences.getLong(key, 0)) }, { putLong(key, it.toEpochMilli()) })

    private fun favoriteId(key: String) =
        Saved<Int?>({ preferences.getInt(key, 0).takeIf { it != 0 } }, { putInt(key, it ?: 0) })

    private inline fun <reified T : Enum<T>> choice(
        key: String,
        standard: T,
    ) = Saved({ preferences.getString(key, null)?.let { enumValueOf<T>(it) } ?: standard }, { putString(key, it.name) })

    init {
        if (preferences.contains("home")) moveHomeToFavorites(context.getString(R.string.home))
    }

    /** Before there were favorites, home was the only other place, with a switch for showing it while the person is away. */
    private fun moveHomeToFavorites(label: String) {
        val place = readPlace("home") ?: return
        val home = Favorite(1, label, City(place, preferences.getString("home_address", null) ?: place.name))
        val editor = preferences.edit().putString("favorites", JSONArray(listOf(home.toJson())).toString())
        if (preferences.getBoolean("shows_home", true)) editor.putInt("shown_when_away", home.id)
        preferences.all.keys
            .filter { it == "home" || it == "shows_home" || it.startsWith("home_") }
            .forEach(editor::remove)
        editor.apply()
    }

    val followsPhone: Boolean
        get() = preferences.getBoolean("follows_phone", false)

    /**
     * The picked city, or where the phone was last found when following it. Null until one is known. Notifications are
     * about this one, whatever the widget shows.
     */
    val place: Place?
        get() = readPlace(if (followsPhone) "phone_place" else "city")

    fun followPhone() {
        favoriteShown = null
        if (followsPhone) return
        forgetForecast()
        preferences.edit().putBoolean("follows_phone", true).apply()
    }

    fun pickCity(city: Place) {
        favoriteShown = null
        if (city != place) {
            forgetForecast()
            // It may take long to get it anew, or there is no internet.
            favorites.find { it.city.place == city }?.let { copyWeatherOf(it.id) }
        }
        preferences
            .edit()
            .putBoolean("follows_phone", false)
            .putString("city", city.toJson().toString())
            .apply()
    }

    fun stopFollowingPhone() {
        if (followsPhone) goOnWithFavorites()
    }

    /** Has the first favorite as the main place. Without one, the person has to choose a place again. */
    private fun goOnWithFavorites() {
        val first = favorites.firstOrNull()
        if (first != null) return pickCity(first.city.place)
        forgetForecast()
        preferences
            .edit()
            .putBoolean("follows_phone", false)
            .remove("city")
            .apply()
    }

    /** The old place's weather must not stand in for the new one's, however long that takes to arrive. */
    private fun forgetForecast() =
        preferences
            .edit()
            .remove("forecast")
            // Two addresses in one city have the same name.
            .remove("forecast_place")
            .remove("told_of_rain_until")
            .remove("told_of_warnings")
            .apply()

    /** In the order the person added them. */
    val favorites: List<Favorite>
        get() {
            val json = JSONArray(preferences.getString("favorites", null) ?: return emptyList())
            return List(json.length()) { Favorite.fromJson(json.getJSONObject(it)) }
        }

    private fun saveFavorites(favorites: List<Favorite>) =
        preferences.edit().putString("favorites", JSONArray(favorites.map(Favorite::toJson)).toString()).apply()

    /** Changes the favorite [id], or adds one. */
    fun saveFavorite(
        label: String,
        city: City,
        id: Int? = null,
    ) {
        val favorites = favorites
        val old = favorites.find { it.id == id }
        if (old == null) {
            saveFavorites(favorites + Favorite((favorites.maxOfOrNull(Favorite::id) ?: 0) + 1, label, city))
        } else {
            saveFavorites(favorites.map { if (it == old) Favorite(old.id, label, city) else it })
            if (old.city.place != city.place) forgetWeatherOf(old.id)
        }
        // Who follows no phone and picked no city has the first favorite as the main place, also when that moves.
        val isMain = place == null || (place == old?.city?.place && place != city.place)
        if (!followsPhone && isMain) pickCity(city.place)
    }

    fun removeFavorite(id: Int) {
        val (removed, others) = favorites.partition { it.id == id }
        saveFavorites(others)
        if (!followsPhone && removed.any { it.city.place == place }) goOnWithFavorites()
        if (favoriteShown == id) favoriteShown = null
        if (idShownWhenAway == id) idShownWhenAway = null
        forgetWeatherOf(id)
    }

    /** Has the weather that is saved for a favorite also as that of [place]. */
    private fun copyWeatherOf(favoriteId: Int) {
        val prefix = prefixOf(favoriteId)
        val editor = preferences.edit()
        for (key in listOf("forecast", "forecast_place", "observed", "us_hours", "warnings", "warnings_place")) {
            editor.putString(key, preferences.getString(prefix + key, null))
        }
        for (key in listOf("forecast_time", "us_hours_time")) {
            editor.putLong(key, preferences.getLong(prefix + key, 0))
        }
        editor.apply()
    }

    private fun forgetWeatherOf(favoriteId: Int) {
        val editor = preferences.edit()
        preferences.all.keys
            .filter { it.startsWith(prefixOf(favoriteId)) }
            .forEach(editor::remove)
        editor.apply()
    }

    /** What the names of a place's saved weather begin with. Those of [place], which has no [favoriteId], stand alone. */
    private fun prefixOf(favoriteId: Int?): String = if (favoriteId == null) "" else "favorite_${favoriteId}_"

    /** What the widget shows in turn: [place], then the favorites. One that [place] is at isn't shown twice. */
    val places: List<WidgetPlace>
        get() {
            val favorites = favorites
            val place = place
            val reach = if (followsPhone) AROUND_FAVORITE else SAME_WEATHER
            val here =
                place?.let {
                    favorites
                        .filter { favorite -> favorite.city.place.metersTo(it) < reach }
                        .minByOrNull { favorite -> favorite.city.place.metersTo(it) }
                }
            return listOfNotNull(place?.let { WidgetPlace(here?.name ?: it.name, it, favoriteId = null) }) +
                favorites.filter { it != here }.map { WidgetPlace(it.name, it.city.place, it.id) }
        }

    /** The one the person switched to. Null for [place]. */
    private var favoriteShown: Int? by favoriteId("favorite_shown")

    /** The one of [places] that the widget shows now. */
    val shown: WidgetPlace?
        get() {
            val places = places
            return places.find { it.favoriteId == favoriteShown } ?: places.firstOrNull()
        }

    /** Whether the widget leaves out the name of a favorite while there is no other place to show. */
    var hidesOnlyPlace: Boolean by flag("hides_only_place")

    /** Whether the only one of [places] is a favorite. With one, the phone's place is only alone while it is there. */
    val isOnlyAtFavorite: Boolean
        get() = favorites.isNotEmpty() && places.size == 1

    fun showNextPlace() {
        val places = places
        if (places.isEmpty()) return
        favoriteShown = places[(places.indexOf(shown) + 1) % places.size].favoriteId
    }

    /** Every place whose weather the app keeps, the one in view first. By the favorite's id, and null for [place]. */
    val placesToFetch: Map<Int?, Place>
        get() {
            val all = listOf(null to place) + favorites.map { it.id to it.city.place }
            val shownId = shown?.favoriteId
            return all
                .sortedBy { (id, _) -> id != shownId }
                .mapNotNull { (id, place) -> place?.let { id to it } }
                .toMap()
        }

    /** The [placesToFetch], each once: [place] is often one of the favorites, too. With all its ids there. */
    val idsToFetch: Map<Place, List<Int?>>
        get() = placesToFetch.entries.groupBy({ it.value }, { it.key })

    /** When the last rain that the person was told of ends. */
    var toldOfRainUntil: Instant by time("told_of_rain_until")

    /**
     * The official ones for the favorite [favoriteId], or for [place] without one, the worst first. Empty while those
     * saved are of another place.
     */
    fun warnings(favoriteId: Int? = null): List<Warning> {
        val prefix = prefixOf(favoriteId)
        val savedFor = preferences.getString(prefix + "warnings_place", null)
        if (savedFor != placesToFetch[favoriteId]?.name) return emptyList()
        return preferences.getString(prefix + "warnings", null)?.let(Warning::listFromJson).orEmpty()
    }

    fun saveWarnings(
        place: Place,
        warnings: List<Warning>,
        favoriteId: Int? = null,
    ) = preferences
        .edit()
        .putString(prefixOf(favoriteId) + "warnings_place", place.name)
        .putString(prefixOf(favoriteId) + "warnings", Warning.listToJson(Warning.worstFirst(warnings)))
        .apply()

    /** The [warnings] of the 24 hours from [start] on. */
    fun warningsFrom(
        start: Instant,
        favoriteId: Int? = null,
    ): List<Warning> = warnings(favoriteId).filter { it.end > start && it.start < start + Duration.ofDays(1) }

    /** What warnings the person was told of, each with its end. */
    var toldOfWarnings: Map<String, Instant>
        get() {
            val json = JSONObject(preferences.getString("told_of_warnings", null) ?: return emptyMap())
            return json.keys().asSequence().associateWith { Instant.ofEpochMilli(json.getLong(it)) }
        }
        set(value) {
            val json = JSONObject(value.mapValues { it.value.toEpochMilli() })
            preferences.edit().putString("told_of_warnings", json.toString()).apply()
        }

    /** How many days the widget shows, today included. */
    var daysShown: Int by number("days_shown", 3)

    /** How many of them stand on the line at once. Arrows lead to the others. */
    var daysPerLine: Int by number("days_per_line", 4)

    var temperatureUnit: TemperatureUnit by choice("temperature_unit", TemperatureUnit.CELSIUS)

    /** Whether temperatures are what they feel like. */
    var showsFeelsLike: Boolean by flag("shows_feels_like")

    var showsChanceOfRain: Boolean by flag("shows_chance_of_rain")

    /** Whether the temperatures of the hours stand on a curve. Without it they are level. */
    var showsTemperatureLine: Boolean by flag("shows_temperature_line", true)

    /** Whether that curve has the colors of the weather. */
    var colorsLineByWeather: Boolean by flag("colors_line_by_weather", true)

    /** The color of each kind of weather in that curve. What isn't in a new map gets its standard one back. */
    var lineColors: Map<LineColor, Int>
        get() = LineColor.entries.associateWith { preferences.getInt("line_color_${it.name}", it.standard) }
        set(value) {
            val editor = preferences.edit()
            for (kind in LineColor.entries) {
                val color = value[kind]?.takeIf { it != kind.standard }
                if (color == null) {
                    editor.remove("line_color_${kind.name}")
                } else {
                    editor.putInt("line_color_${kind.name}", color)
                }
            }
            editor.apply()
        }

    /** From how many degrees of [temperatureUnit] on a sunny hour is hot. Each unit has its own round number. */
    var hotFrom: Int
        get() = temperatureUnit.run { preferences.getInt("hot_from_$name", standardHot) }
        set(value) = preferences.edit().putInt("hot_from_${temperatureUnit.name}", value).apply()

    /** Whether the hours have weather icons. They do in any case when no colored curve shows the weather. */
    var showsHourIcons: Boolean by flag("shows_hour_icons", true)

    /** Whether sunrises and sunsets stand between the hours. */
    var showsSunTimes: Boolean by flag("shows_sun_times", true)

    /** Whether the widget has a button that gets new weather at once. */
    var showsRefreshButton: Boolean by flag("shows_refresh_button")

    /** Whether the widget has a button that opens the app. */
    var showsSettingsButton: Boolean by flag("shows_settings_button")

    /** Whether the widget opens the settings only when the person holds it down, and no longer when they tap it. */
    var holdsForSettings: Boolean by flag("holds_for_settings")

    var clockPlace: ClockPlace
        get() =
            when (val saved = preferences.getString("clock_place", null)) {
                null -> ClockPlace.OFF

                // From the first version with a clock, where it had a line of its own.
                "OWN_LINE" -> ClockPlace.MIDDLE

                else -> ClockPlace.valueOf(saved)
            }
        set(value) = preferences.edit().putString("clock_place", value.name).apply()

    var clockStyle: ClockStyle by choice("clock_style", ClockStyle.PLAIN)

    var look: WidgetLook
        get() =
            WidgetLook(
                theme = WidgetTheme.valueOf(preferences.getString("widget_theme", null) ?: "DARK"),
                background = BackgroundColor.valueOf(preferences.getString("background_color", null) ?: "PLAIN"),
                isFrosted = preferences.getBoolean("is_frosted", false),
                sky = SkyBackground.valueOf(preferences.getString("sky_background", null) ?: "OFF"),
                transparency = preferences.getInt("background_transparency", 0),
                icons = IconPack.valueOf(preferences.getString("icon_pack", null) ?: "CLASSIC"),
                movesIcons = preferences.getBoolean("moves_icons", false),
            )
        set(value) =
            preferences
                .edit()
                .putString("widget_theme", value.theme.name)
                .putString("background_color", value.background.name)
                .putBoolean("is_frosted", value.isFrosted)
                .putString("sky_background", value.sky.name)
                .putInt("background_transparency", value.transparency)
                .putString("icon_pack", value.icons.name)
                .putBoolean("moves_icons", value.movesIcons)
                .apply()

    /** One of [REFRESH_CHOICES]. Versions up to 1.15 also saved others, which become the next shorter one. */
    var refreshEvery: Duration
        get() {
            val saved = Duration.ofMinutes(preferences.getLong("refresh_minutes", 60))
            return REFRESH_CHOICES.last { it <= saved }
        }
        set(value) = preferences.edit().putLong("refresh_minutes", value.toMinutes()).apply()

    fun savePhonePlace(place: Place) {
        preferences
            .edit()
            .putString("phone_place", place.toJson().toString())
            .putLong("phone_place_time", Instant.now().toEpochMilli())
            .apply()
        // The phone came to the favorite in view. When it leaves, the widget goes with it.
        if (places.none { it.favoriteId == favoriteShown }) favoriteShown = null
    }

    /** When the phone was last found, which an earlier version didn't save. */
    val phonePlaceAt: Instant
        get() = Instant.ofEpochMilli(preferences.getLong("phone_place_time", 0))

    /** Where GPS last said that the phone is. Earlier versions didn't save when, which counts as long ago. */
    var sureSpot: SureSpot?
        get() {
            val json = JSONObject(preferences.getString("sure_spot", null) ?: return null)
            val spot = Spot(json.getDouble("latitude"), json.getDouble("longitude"))
            return SureSpot(spot, Instant.ofEpochMilli(json.optLong("time")))
        }
        set(value) {
            val json =
                value?.let { (spot, at) ->
                    JSONObject()
                        .put("latitude", spot.latitude)
                        .put("longitude", spot.longitude)
                        .put("time", at.toEpochMilli())
                }
            preferences.edit().putString("sure_spot", json?.toString()).apply()
        }

    /** When GPS was last asked, whether it answered or not. */
    var askedGpsAt: Instant by time("asked_gps")

    /** When the phone last knew anything of where it is, or was asked while the app was open. */
    var askedPhoneAt: Instant by time("asked_phone")

    /**
     * Whether the person wants the phone's place, which is older than they want. The weather can be new even so: where
     * the phone's location is only allowed while the app is open, the background goes on with the last place.
     */
    val isPhoneDue: Boolean
        get() = followsPhone && hasPassed(refreshEvery, since = askedPhoneAt, Instant.now())

    /** Of the favorite that the widget also shows while the phone is in another state or country, if any. */
    var idShownWhenAway: Int? by favoriteId("shown_when_away")

    /** The favorite to show beside the one in view. Null unless the phone is in another state or country. */
    val shownBeside: Favorite?
        get() {
            val place = place ?: return null
            val id = idShownWhenAway
            if (!followsPhone || shown?.favoriteId == id) return null
            return favorites.find { it.id == id && it.city.place.area != place.area }
        }

    /** Whether the last weather of any place is older than the person wants, by [late], or still missing. */
    fun isRefreshDue(
        now: Instant = Instant.now(),
        late: Duration = Duration.ZERO,
    ): Boolean = isForecastDue(now, late) || placesToFetch.any { (id, place) -> isDue(id, place, now, late) }

    /** As [isRefreshDue], whatever is known about the favorites. */
    fun isForecastDue(
        now: Instant = Instant.now(),
        late: Duration = Duration.ZERO,
    ): Boolean {
        val place = place ?: return followsPhone
        return isDue(null, place, now, late)
    }

    private fun isDue(
        favoriteId: Int?,
        place: Place,
        now: Instant,
        late: Duration,
    ): Boolean {
        val prefix = prefixOf(favoriteId)
        return preferences.getString(prefix + "forecast_place", null) != place.name ||
            hasPassed(refreshEvery + late, since = fetchedAt(prefix), now)
    }

    /** Also when [since] is still ahead, because someone has set the clock back. */
    private fun hasPassed(
        time: Duration,
        since: Instant,
        now: Instant,
    ): Boolean = since > now || since + time <= now

    /** How many hours the widget shows. */
    var hoursShown: Int by number("hours_shown", 0)

    /** As [daysPerLine]. */
    var hoursPerLine: Int by number("hours_per_line", 6)

    /** How many hours lie between two that the widget shows. */
    var hourStep: Int by number("hour_step", 1)

    /** Of [place]. */
    val forecast: Forecast?
        get() = forecastOf(null)

    /** Of the place in view, under the name that the widget has for it. */
    val shownForecast: Forecast?
        get() {
            val shown = shown ?: return forecast
            val forecast = forecastOf(shown.favoriteId) ?: return null
            // Where the phone just came, it is still that of the last place.
            return if (forecast.placeName == shown.place.name) forecast.copy(placeName = shown.name) else forecast
        }

    fun forecastOf(favoriteId: Int?): Forecast? {
        val prefix = prefixOf(favoriteId)
        val json = preferences.getString(prefix + "forecast", null) ?: return null
        val observed = preferences.getString(prefix + "observed", null)?.let(Condition::valueOf)
        val usHours = preferences.getString(prefix + "us_hours", null)
        return Forecast(
            placeName = preferences.getString(prefix + "forecast_place", null).orEmpty(),
            fetchedAt = fetchedAt(prefix),
            weather = weatherIn(prefix, json, usHours).seenAs(observed),
        )
    }

    /** Reads the answers [json] and [usHours] only when they are new: it takes long, and each drawing needs it several times. */
    private fun weatherIn(
        prefix: String,
        json: String,
        usHours: String?,
    ): Weather {
        val isFelt = showsFeelsLike
        lastRead[prefix]
            ?.takeIf { it.weather.isFelt == isFelt && it.json == json && it.usHours == usHours }
            ?.let { return it.weather }
        val better = usHours?.let(WeatherGov::parseHours).orEmpty()
        val weather = OpenMeteo.parseForecast(json, isFelt).with(better)
        lastRead += prefix to ReadForecast(json, usHours, weather)
        return weather
    }

    private class ReadForecast(
        val json: String,
        val usHours: String?,
        val weather: Weather,
    )

    private fun fetchedAt(prefix: String): Instant =
        Instant.ofEpochMilli(preferences.getLong(prefix + "forecast_time", 0))

    /** For the favorite [favoriteId], or for [place] without one. */
    fun saveForecast(
        forecast: FetchedForecast,
        favoriteId: Int? = null,
    ) {
        val prefix = prefixOf(favoriteId)
        val editor = preferences.edit()
        if (forecast.usHours != null || !hasRecentUsHours(prefix, forecast)) {
            editor
                .putString(prefix + "us_hours", forecast.usHours)
                .putLong(prefix + "us_hours_time", forecast.fetchedAt.toEpochMilli())
        }
        editor
            .putString(prefix + "forecast", forecast.json)
            .putString(prefix + "observed", forecast.observed?.name)
            .putString(prefix + "forecast_place", forecast.placeName)
            .putLong(prefix + "forecast_time", forecast.fetchedAt.toEpochMilli())
            .apply()
    }

    /** Whether the saved hours of [WeatherGov] can stand in for those that [forecast] had to do without. */
    private fun hasRecentUsHours(
        prefix: String,
        forecast: FetchedForecast,
    ): Boolean {
        val savedAt = Instant.ofEpochMilli(preferences.getLong(prefix + "us_hours_time", 0))
        return preferences.getString(prefix + "forecast_place", null) == forecast.placeName &&
            Duration.between(savedAt, forecast.fetchedAt) < US_HOURS_LAST
    }

    private fun readPlace(key: String): Place? =
        preferences.getString(key, null)?.let { Place.fromJson(JSONObject(it)) }

    companion object {
        /** By what the names of its saved weather begin with. */
        @Volatile
        private var lastRead = emptyMap<String, ReadForecast>()

        /** In meters. So near a favorite, the phone is there, also when it goes for a walk or doesn't know its place well. */
        private const val AROUND_FAVORITE = 5_000f

        /** In meters. Forecasts are for squares of a kilometer or more. */
        const val SAME_WEATHER = 1_000f

        /** After that, Open-Meteo's new hours are the better ones. */
        private val US_HOURS_LAST = Duration.ofHours(6)

        /** In the order of R.array.refresh_choices. Android runs nothing more often than every 15 minutes. */
        val REFRESH_CHOICES: List<Duration> =
            listOf(15L, 30L, 60L, 120L, 240L, 480L, 720L, 1440L).map(Duration::ofMinutes)
    }
}
