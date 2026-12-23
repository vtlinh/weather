package vu.linh.weather

import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.DateTimeException
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Open-Meteo's free API, which needs no key. [get] blocks and can throw [IOException]; reading an answer
 * can throw [JSONException].
 */
object OpenMeteo {
    /** Seven days, so the widget still has the right three after days without a connection. */
    fun forecastUrl(place: Place): String =
        "https://api.open-meteo.com/v1/forecast" +
            // About a kilometre: all a forecast needs, and no more than that about where the person is.
            "?latitude=%.2f&longitude=%.2f".format(Locale.ROOT, place.latitude, place.longitude) +
            "&current=temperature_2m,weather_code,is_day" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
            "&timezone=auto&forecast_days=7"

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
            condition = Condition.of(current.getInt("weather_code")),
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
            val country = city.optString("country")
            City(
                place = Place(joinName(name, country), city.getDouble("latitude"), city.getDouble("longitude")),
                fullName = joinName(name, city.optString("admin1"), country),
            )
        }
    }

    fun get(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Open-Meteo answered ${connection.responseCode}")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }
}

/** A search result. [fullName] also has the region, to tell cities of the same name apart. */
data class City(
    val place: Place,
    val fullName: String,
)

/** "London, United Kingdom", leaving out parts that are empty or repeat the one before. */
fun joinName(vararg parts: String?): String =
    parts
        .filterNot { it.isNullOrBlank() }
        .distinct()
        .joinToString(", ")
