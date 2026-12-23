package vu.linh.weather

import android.content.Context
import org.json.JSONObject
import java.time.Duration
import java.time.Instant

data class Forecast(
    val placeName: String,
    val fetchedAt: Instant,
    val weather: Weather,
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
    private fun forgetForecast() = preferences.edit().remove("forecast").apply()

    /** How many days the widget shows, today included. */
    var daysShown: Int
        get() = preferences.getInt("days_shown", 3)
        set(value) = preferences.edit().putInt("days_shown", value).apply()

    var refreshEvery: Duration
        get() = Duration.ofMinutes(preferences.getLong("refresh_minutes", 60))
        set(value) = preferences.edit().putLong("refresh_minutes", value.toMinutes()).apply()

    fun savePhonePlace(place: Place) = preferences.edit().putString("phone_place", place.toJson()).apply()

    val forecast: Forecast?
        get() {
            val json = preferences.getString("forecast", null) ?: return null
            val observed = preferences.getString("observed", null)?.let(Condition::valueOf)
            return Forecast(
                placeName = preferences.getString("forecast_place", null).orEmpty(),
                fetchedAt = Instant.ofEpochMilli(preferences.getLong("forecast_time", 0)),
                weather = OpenMeteo.parseForecast(json).seenAs(observed),
            )
        }

    /** [json] is Open-Meteo's answer, which must have parsed. [observed] is what a weather station sees, if any. */
    fun saveForecast(
        placeName: String,
        json: String,
        fetchedAt: Instant,
        observed: Condition? = null,
    ) = preferences
        .edit()
        .putString("forecast", json)
        .putString("observed", observed?.name)
        .putString("forecast_place", placeName)
        .putLong("forecast_time", fetchedAt.toEpochMilli())
        .apply()

    private fun readPlace(key: String): Place? {
        val json = JSONObject(preferences.getString(key, null) ?: return null)
        return Place(json.getString("name"), json.getDouble("latitude"), json.getDouble("longitude"))
    }

    private fun Place.toJson() =
        JSONObject()
            .put("name", name)
            .put("latitude", latitude)
            .put("longitude", longitude)
            .toString()
}
