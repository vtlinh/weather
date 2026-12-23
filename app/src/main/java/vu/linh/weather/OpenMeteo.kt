package vu.linh.weather

import org.json.JSONException
import org.json.JSONObject
import java.net.URLEncoder
import java.time.DateTimeException
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Open-Meteo's free API, which needs no key. Reading an answer can throw [JSONException].
 */
object OpenMeteo {
    /** The most days there are, so the widget still has enough after days without a connection. */
    fun forecastUrl(place: Place): String =
        "https://api.open-meteo.com/v1/forecast" +
            // About a hundred meters: far finer than the squares of any weather model, and it finds the
            // height of the ground, which Open-Meteo corrects the temperature for.
            "?latitude=%.3f&longitude=%.3f".format(Locale.ROOT, place.latitude, place.longitude) +
            "&current=temperature_2m,weather_code,is_day,precipitation,cloud_cover" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
            "&timezone=auto&forecast_days=16"

    fun parseForecast(json: String): Weather =
        try {
            readForecast(json)
        } catch (e: DateTimeException) {
            throw JSONException("Unknown date or time zone in the forecast", e)
        }

    private fun readForecast(json: String): Weather {
        val root = JSONObject(json)
        val current = root.getJSONObject("current")
        val daily = root.getJSONObject("daily")
        val dates = daily.getJSONArray("time")
        val codes = daily.getJSONArray("weather_code")
        val highs = daily.getJSONArray("temperature_2m_max")
        val lows = daily.getJSONArray("temperature_2m_min")
        return Weather(
            temperature = current.getDouble("temperature_2m").roundToInt(),
            condition = currentCondition(current),
            isDay = current.getInt("is_day") == 1,
            zone = ZoneId.of(root.getString("timezone")),
            forecast =
                List(dates.length()) {
                    Day(
                        date = LocalDate.parse(dates.getString(it)),
                        condition = Condition.of(codes.getInt(it)),
                        high = highs.getDouble(it).roundToInt(),
                        low = lows.getDouble(it).roundToInt(),
                    )
                },
        )
    }

    /** The model can call it a storm because one is likely, while not a drop falls. Then only its clouds count. */
    private fun currentCondition(current: JSONObject): Condition {
        val condition = Condition.of(current.getInt("weather_code"))
        val isDry = current.optDouble("precipitation") == 0.0
        return if (condition.isWet && isDry) Condition.ofClouds(current.getInt("cloud_cover")) else condition
    }

    fun citySearchUrl(
        name: String,
        language: String,
    ): String =
        "https://geocoding-api.open-meteo.com/v1/search?count=8" +
            "&name=${URLEncoder.encode(name, "UTF-8")}&language=${URLEncoder.encode(language, "UTF-8")}"

    fun parseCities(json: String): List<City> {
        val results = JSONObject(json).optJSONArray("results") ?: return emptyList()
        return List(results.length()) {
            val city = results.getJSONObject(it)
            val name = city.getString("name")
            val region = city.optString("admin1")
            val country = city.optString("country")
            val shortName = placeName(name, region, country, city.optString("country_code")) ?: name
            City(
                place = Place(shortName, city.getDouble("latitude"), city.getDouble("longitude")),
                fullName = joinName(name, region, country),
            )
        }
    }
}

/** A search result. [fullName] also has the region, to tell cities of the same name apart. */
data class City(
    val place: Place,
    val fullName: String,
)
