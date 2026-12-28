package vu.linh.weather

import android.content.Context
import org.json.JSONObject
import java.time.Duration
import java.time.Instant

data class Forecast(
    val placeName: String,
    val fetchedAt: Instant,
    val weather: Weather,
) {
    /** The weather at [now]: as fetched while that is recent, then what was forecast for this hour. */
    fun weatherAt(now: Instant): Weather =
        if (Duration.between(fetchedAt, now) < RECENT) weather else weather.forecastFor(now)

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

/** What the app remembers: the place the person wants, and the last forecast fetched. */
class WeatherStore(
    context: Context,
) {
    private val preferences = context.getSharedPreferences("weather", Context.MODE_PRIVATE)

    val followsPhone: Boolean
        get() = preferences.getBoolean("follows_phone", false)

    /** The picked city, or where the phone was last found when following it. Null until one is known. */
    val place: Place?
        get() = readPlace(if (followsPhone) "phone_place" else "city")

    fun followPhone() {
        if (followsPhone) return
        forgetForecast()
        preferences.edit().putBoolean("follows_phone", true).apply()
    }

    fun pickCity(city: Place) {
        if (city == place && !followsPhone) return
        forgetForecast()
        preferences
            .edit()
            .putBoolean("follows_phone", false)
            .putString("city", city.toJson())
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

    /** When the last rain that the person was told of ends. */
    var toldOfRainUntil: Instant
        get() = Instant.ofEpochMilli(preferences.getLong("told_of_rain_until", 0))
        set(value) = preferences.edit().putLong("told_of_rain_until", value.toEpochMilli()).apply()

    /** The official ones for [place], the worst first. Empty while those saved are of another place. */
    val warnings: List<Warning>
        get() {
            if (preferences.getString("warnings_place", null) != place?.name) return emptyList()
            return preferences.getString("warnings", null)?.let(Warning::listFromJson).orEmpty()
        }

    fun saveWarnings(
        place: Place,
        warnings: List<Warning>,
    ) = preferences
        .edit()
        .putString("warnings_place", place.name)
        .putString("warnings", Warning.listToJson(Warning.worstFirst(warnings)))
        .apply()

    /** The [warnings] of the 24 hours from [start] on. */
    fun warningsFrom(start: Instant): List<Warning> =
        warnings.filter { it.end > start && it.start < start + Duration.ofDays(1) }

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
    var daysShown: Int
        get() = preferences.getInt("days_shown", 3)
        set(value) = preferences.edit().putInt("days_shown", value).apply()

    /** How many of them stand on the line at once. Arrows lead to the others. */
    var daysPerLine: Int
        get() = preferences.getInt("days_per_line", 4)
        set(value) = preferences.edit().putInt("days_per_line", value).apply()

    var temperatureUnit: TemperatureUnit
        get() = TemperatureUnit.valueOf(preferences.getString("temperature_unit", null) ?: "CELSIUS")
        set(value) = preferences.edit().putString("temperature_unit", value.name).apply()

    /** Whether temperatures are what they feel like. */
    var showsFeelsLike: Boolean
        get() = preferences.getBoolean("shows_feels_like", false)
        set(value) = preferences.edit().putBoolean("shows_feels_like", value).apply()

    var showsChanceOfRain: Boolean
        get() = preferences.getBoolean("shows_chance_of_rain", false)
        set(value) = preferences.edit().putBoolean("shows_chance_of_rain", value).apply()

    /** Whether the temperatures of the hours stand on a curve. Without it they are level. */
    var showsTemperatureLine: Boolean
        get() = preferences.getBoolean("shows_temperature_line", true)
        set(value) = preferences.edit().putBoolean("shows_temperature_line", value).apply()

    /** Whether that curve has the colors of the weather. */
    var colorsLineByWeather: Boolean
        get() = preferences.getBoolean("colors_line_by_weather", true)
        set(value) = preferences.edit().putBoolean("colors_line_by_weather", value).apply()

    /** Whether the hours have weather icons. They do in any case when no colored curve shows the weather. */
    var showsHourIcons: Boolean
        get() = preferences.getBoolean("shows_hour_icons", true)
        set(value) = preferences.edit().putBoolean("shows_hour_icons", value).apply()

    /** Whether sunrises and sunsets stand between the hours. */
    var showsSunTimes: Boolean
        get() = preferences.getBoolean("shows_sun_times", true)
        set(value) = preferences.edit().putBoolean("shows_sun_times", value).apply()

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

    fun savePhonePlace(place: Place) = preferences.edit().putString("phone_place", place.toJson()).apply()

    /** Where GPS last said that the phone is. */
    var sureSpot: Spot?
        get() {
            val json = JSONObject(preferences.getString("sure_spot", null) ?: return null)
            return Spot(json.getDouble("latitude"), json.getDouble("longitude"))
        }
        set(value) {
            val json = value?.let { JSONObject().put("latitude", it.latitude).put("longitude", it.longitude) }
            preferences.edit().putString("sure_spot", json?.toString()).apply()
        }

    /** When the phone last knew anything of where it is, or was asked while the app was open. */
    var askedPhoneAt: Instant
        get() = Instant.ofEpochMilli(preferences.getLong("asked_phone", 0))
        set(value) = preferences.edit().putLong("asked_phone", value.toEpochMilli()).apply()

    /**
     * Whether the person wants the phone's place, which is older than they want. The weather can be new even so: where
     * the phone's location is only allowed while the app is open, the background goes on with the last place.
     */
    val isPhoneDue: Boolean
        get() = followsPhone && askedPhoneAt + refreshEvery <= Instant.now()

    /** Where the person lives, if they said so. Its full name is only the city's when a version up to 1.94 saved it. */
    var home: City?
        get() = readPlace("home")?.let { City(it, preferences.getString("home_address", null) ?: it.name) }
        set(value) =
            preferences
                .edit()
                .putString("home", value?.place?.toJson())
                .putString("home_address", value?.fullName)
                .remove("home_forecast")
                .remove("home_forecast_place")
                .apply()

    /** Whether the widget also shows the weather at home while the person is away. */
    var showsHome: Boolean
        get() = preferences.getBoolean("shows_home", true)
        set(value) = preferences.edit().putBoolean("shows_home", value).apply()

    /** The home to show the weather of: null unless the phone is in another state or country. */
    val homeWhenAway: Place?
        get() = home?.place?.takeIf { showsHome && followsPhone && place != null && place?.area != it.area }

    /** Whether the last weather at [place] or at home is older than the person wants, by [late], or still missing. */
    fun isRefreshDue(
        now: Instant = Instant.now(),
        late: Duration = Duration.ZERO,
    ): Boolean {
        val home = homeWhenAway
        return isForecastDue(now, late) || (home != null && homeForecast.isDue(home, now, late))
    }

    /** As [isRefreshDue], whatever is known about home. */
    fun isForecastDue(
        now: Instant = Instant.now(),
        late: Duration = Duration.ZERO,
    ): Boolean {
        val place = place ?: return followsPhone
        return forecast.isDue(place, now, late)
    }

    private fun Forecast?.isDue(
        place: Place,
        now: Instant,
        late: Duration,
    ) = this?.placeName != place.name || fetchedAt + refreshEvery + late <= now

    /** How many hours the widget shows. */
    var hoursShown: Int
        get() = preferences.getInt("hours_shown", 0)
        set(value) = preferences.edit().putInt("hours_shown", value).apply()

    /** As [daysPerLine]. */
    var hoursPerLine: Int
        get() = preferences.getInt("hours_per_line", 6)
        set(value) = preferences.edit().putInt("hours_per_line", value).apply()

    /** How many hours lie between two that the widget shows. */
    var hourStep: Int
        get() = preferences.getInt("hour_step", 1)
        set(value) = preferences.edit().putInt("hour_step", value).apply()

    val forecast: Forecast?
        get() = readForecast("")

    val homeForecast: Forecast?
        get() = readForecast("home_")

    fun saveForecast(forecast: FetchedForecast) = write("", forecast)

    fun saveHomeForecast(forecast: FetchedForecast) = write("home_", forecast)

    private fun readForecast(prefix: String): Forecast? {
        val json = preferences.getString(prefix + "forecast", null) ?: return null
        val observed = preferences.getString(prefix + "observed", null)?.let(Condition::valueOf)
        val usHours = preferences.getString(prefix + "us_hours", null)?.let(WeatherGov::parseHours).orEmpty()
        return Forecast(
            placeName = preferences.getString(prefix + "forecast_place", null).orEmpty(),
            fetchedAt = Instant.ofEpochMilli(preferences.getLong(prefix + "forecast_time", 0)),
            weather = OpenMeteo.parseForecast(json, showsFeelsLike).with(usHours).seenAs(observed),
        )
    }

    private fun write(
        prefix: String,
        forecast: FetchedForecast,
    ) {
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

    private fun readPlace(key: String): Place? {
        val json = JSONObject(preferences.getString(key, null) ?: return null)
        return Place(
            json.getString("name"),
            json.getDouble("latitude"),
            json.getDouble("longitude"),
            json.text("country_code"),
        )
    }

    private fun Place.toJson() =
        JSONObject()
            .put("name", name)
            .put("latitude", latitude)
            .put("longitude", longitude)
            .put("country_code", countryCode)
            .toString()

    companion object {
        /** After that, Open-Meteo's new hours are the better ones. */
        private val US_HOURS_LAST = Duration.ofHours(6)

        /** In the order of R.array.refresh_choices. Android runs nothing more often than every 15 minutes. */
        val REFRESH_CHOICES: List<Duration> =
            listOf(15L, 30L, 60L, 120L, 240L, 480L, 720L, 1440L).map(Duration::ofMinutes)
    }
}
