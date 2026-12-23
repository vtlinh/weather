package vu.linh.weather

import org.json.JSONArray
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
            "&current=temperature_2m,apparent_temperature,weather_code,is_day,precipitation,cloud_cover" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
            ",apparent_temperature_max,apparent_temperature_min,precipitation_probability_max" +
            // The hours of all those days, for a widget that shows only every few hours.
            "&hourly=temperature_2m,apparent_temperature,weather_code,is_day" +
            ",precipitation,precipitation_probability,cloud_cover" +
            "&timezone=auto&forecast_days=16"

    /** With [feelsLike], its temperatures are what they feel like. */
    fun parseForecast(
        json: String,
        feelsLike: Boolean = false,
    ): Weather =
        try {
            readForecast(JSONObject(json), if (feelsLike) "apparent_temperature" else "temperature_2m")
        } catch (e: DateTimeException) {
            throw JSONException("Unknown date or time zone in the forecast", e)
        }

    /** A forecast that an older version of the app fetched can lack [temperature]. Then it reads the measured one. */
    private fun readForecast(
        root: JSONObject,
        temperature: String,
    ): Weather {
        val current = root.getJSONObject("current")
        val daily = root.getJSONObject("daily")
        val dates = daily.getJSONArray("time")
        val codes = daily.getJSONArray("weather_code")
        val highs = daily.optJSONArray(temperature + "_max") ?: daily.getJSONArray("temperature_2m_max")
        val lows = daily.optJSONArray(temperature + "_min") ?: daily.getJSONArray("temperature_2m_min")
        val chances = daily.optJSONArray("precipitation_probability_max")
        return Weather(
            temperature = current.optDouble(temperature, current.getDouble("temperature_2m")),
            condition =
                conditionOf(
                    current.getInt("weather_code"),
                    current.optDouble("precipitation"),
                    current.optInt("cloud_cover"),
                ),
            isDay = current.getInt("is_day") == 1,
            zone = ZoneId.of(root.getString("timezone")),
            forecast =
                dates.indices().whereKnown(codes, highs, lows).map {
                    Day(
                        date = LocalDate.parse(dates.getString(it)),
                        condition = Condition.of(codes.getInt(it)),
                        high = highs.getDouble(it),
                        low = lows.getDouble(it),
                        chanceOfRain = chances?.percentAt(it),
                    )
                },
            hours = readHours(root, temperature),
        )
    }

    /** Empty in a forecast that an older version of the app fetched. */
    private fun readHours(
        root: JSONObject,
        temperature: String,
    ): List<Hour> {
        val hourly = root.optJSONObject("hourly") ?: return emptyList()
        val times = hourly.getJSONArray("time")
        val codes = hourly.getJSONArray("weather_code")
        val rains = hourly.getJSONArray("precipitation")
        val clouds = hourly.getJSONArray("cloud_cover")
        val days = hourly.getJSONArray("is_day")
        val temperatures = hourly.optJSONArray(temperature) ?: hourly.getJSONArray("temperature_2m")
        val measured = hourly.getJSONArray("temperature_2m")
        val chances = hourly.optJSONArray("precipitation_probability")
        return times.indices().whereKnown(codes, days, temperatures, measured).map {
            Hour(
                time = LocalDateTime.parse(times.getString(it)),
                condition = conditionOf(codes.getInt(it), rains.optDouble(it), clouds.optInt(it)),
                isDay = days.getInt(it) == 1,
                temperature = temperatures.getDouble(it),
                chanceOfRain = chances?.percentAt(it),
                feltDifference = temperatures.getDouble(it) - measured.getDouble(it),
            )
        }
    }

    private fun JSONArray.indices(): IntRange = 0 until length()

    /** A model can end before the last day does. */
    private fun IntRange.whereKnown(vararg values: JSONArray): List<Int> = filter { i -> values.none { it.isNull(i) } }

    private fun JSONArray.percentAt(index: Int): Int? = if (isNull(index)) null else getInt(index)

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
