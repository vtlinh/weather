package vu.linh.weather

import org.json.JSONException
import org.json.JSONObject
import java.net.URLEncoder
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale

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
            // The hours of all those days, for a widget that shows only every few hours.
            "&hourly=temperature_2m,weather_code,is_day,precipitation,cloud_cover" +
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
            temperature = current.getDouble("temperature_2m"),
            condition =
                conditionOf(
                    current.getInt("weather_code"),
                    current.optDouble("precipitation"),
                    current.optInt("cloud_cover"),
                ),
            isDay = current.getInt("is_day") == 1,
            zone = ZoneId.of(root.getString("timezone")),
            forecast =
                List(dates.length()) {
                    Day(
                        date = LocalDate.parse(dates.getString(it)),
                        condition = Condition.of(codes.getInt(it)),
                        high = highs.getDouble(it),
                        low = lows.getDouble(it),
                    )
                },
            hours = readHours(root),
        )
    }

    /** Empty in a forecast that an older version of the app fetched. */
    private fun readHours(root: JSONObject): List<Hour> {
        val hourly = root.optJSONObject("hourly") ?: return emptyList()
        val times = hourly.getJSONArray("time")
        val codes = hourly.getJSONArray("weather_code")
        val rains = hourly.getJSONArray("precipitation")
        val clouds = hourly.getJSONArray("cloud_cover")
        val days = hourly.getJSONArray("is_day")
        val temperatures = hourly.getJSONArray("temperature_2m")
        // The model can end before the last day does.
        val known = (0 until times.length()).filterNot { i -> listOf(codes, days, temperatures).any { it.isNull(i) } }
        return known.map {
            Hour(
                time = LocalDateTime.parse(times.getString(it)),
                condition = conditionOf(codes.getInt(it), rains.optDouble(it), clouds.optInt(it)),
                isDay = days.getInt(it) == 1,
                temperature = temperatures.getDouble(it),
            )
        }
    }

    /** The model can call it a storm because one is likely, while not a drop falls. Then only its clouds count. */
    private fun conditionOf(
        code: Int,
        precipitation: Double,
        clouds: Int,
    ): Condition {
        val condition = Condition.of(code)
        return if (condition.isWet && precipitation == 0.0) Condition.ofClouds(clouds) else condition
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
