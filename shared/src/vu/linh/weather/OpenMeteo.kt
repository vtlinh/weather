package vu.linh.weather

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.net.URLEncoder
import java.time.DateTimeException
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

/**
 * Open-Meteo's free API, which needs no key. Reading an answer can throw [JSONException].
 */
object OpenMeteo {
    private const val MEASURED = "temperature_2m"
    private const val FELT = "apparent_temperature"

    /** The most days there are, so the widget still has enough after days without a connection. */
    fun forecastUrl(place: Place): String =
        "https://api.open-meteo.com/v1/forecast" +
            // About a hundred meters: far finer than the squares of any weather model, and it finds the
            // height of the ground, which Open-Meteo corrects the temperature for.
            "?latitude=%.3f&longitude=%.3f".format(Locale.ROOT, place.latitude, place.longitude) +
            "&current=temperature_2m,apparent_temperature,weather_code,is_day,precipitation,cloud_cover" +
            "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
            ",apparent_temperature_max,apparent_temperature_min,precipitation_probability_max,sunrise,sunset" +
            // The hours of all those days, for a widget that shows only every few hours.
            "&hourly=temperature_2m,apparent_temperature,weather_code,is_day" +
            ",precipitation,precipitation_probability,cloud_cover,wind_gusts_10m,uv_index" +
            "&timezone=auto&forecast_days=16"

    /** With [feelsLike], its temperatures are what they feel like. */
    fun parseForecast(
        json: String,
        feelsLike: Boolean = false,
    ): Weather =
        try {
            readForecast(JSONObject(json), feelsLike)
        } catch (e: DateTimeException) {
            throw JSONException("Unknown date or time zone in the forecast", e)
        }

    /** A forecast that an older version of the app fetched can lack what it feels like. Then it reads what was measured. */
    private fun readForecast(
        root: JSONObject,
        feelsLike: Boolean,
    ): Weather {
        val temperature = if (feelsLike) FELT else MEASURED
        val current = root.getJSONObject("current")
        val daily = root.getJSONObject("daily")
        val dates = daily.getJSONArray("time")
        val codes = daily.getJSONArray("weather_code")
        val highs = daily.optJSONArray(temperature + "_max") ?: daily.getJSONArray(MEASURED + "_max")
        val lows = daily.optJSONArray(temperature + "_min") ?: daily.getJSONArray(MEASURED + "_min")
        val chances = daily.optJSONArray("precipitation_probability_max")
        val sunrises = daily.optJSONArray("sunrise")
        val sunsets = daily.optJSONArray("sunset")
        val clock = PlaceClock(root)
        return Weather(
            temperature = current.optDouble(temperature, current.getDouble(MEASURED)),
            condition =
                conditionOf(
                    current.getInt("weather_code"),
                    current.optDouble("precipitation"),
                    current.optInt("cloud_cover"),
                ),
            isDay = current.getInt("is_day") == 1,
            zone = clock.zone,
            forecast =
                dates.indices().whereKnown(codes, highs, lows).map {
                    val date = LocalDate.parse(dates.getString(it))
                    Day(
                        date = date,
                        condition = Condition.of(codes.getInt(it)),
                        high = highs.getDouble(it),
                        low = lows.getDouble(it),
                        chanceOfRain = chances?.percentAt(it),
                        sunrise = sunrises?.timeOn(date, it, clock),
                        sunset = sunsets?.timeOn(date, it, clock),
                    )
                },
            hours = readHours(root, clock, feelsLike),
            isFelt = feelsLike,
            isSouthern = root.optDouble("latitude") < 0,
        )
    }

    /** Empty in a forecast that an older version of the app fetched. */
    private fun readHours(
        root: JSONObject,
        clock: PlaceClock,
        feelsLike: Boolean,
    ): List<Hour> {
        val hourly = root.optJSONObject("hourly") ?: return emptyList()
        val times = hourly.getJSONArray("time")
        val codes = hourly.getJSONArray("weather_code")
        val rains = hourly.getJSONArray("precipitation")
        val clouds = hourly.getJSONArray("cloud_cover")
        val days = hourly.getJSONArray("is_day")
        val measured = hourly.getJSONArray(MEASURED)
        val felt = hourly.optJSONArray(FELT) ?: measured
        val chances = hourly.optJSONArray("precipitation_probability")
        val gusts = hourly.optJSONArray("wind_gusts_10m")
        val uvIndexes = hourly.optJSONArray("uv_index")
        return times.indices().whereKnown(codes, days, felt, measured).map {
            // What falls, its chance and the gusts are those of the hour before a time, and the rest is at that time.
            val end = if (it + 1 < times.length() && !codes.isNull(it + 1)) it + 1 else it
            val falling = conditionOf(codes.getInt(end), rains.optDouble(end), clouds.optInt(it))
            Hour(
                time = clock.read(times.getString(it)),
                condition = if (falling.isWet) falling else conditionOf(codes.getInt(it), 0.0, clouds.optInt(it)),
                dryCondition = Condition.ofClouds(clouds.optInt(it)),
                isDay = days.getInt(it) == 1,
                temperature = (if (feelsLike) felt else measured).getDouble(it),
                chanceOfRain = chances?.percentAt(end),
                feltDifference = felt.getDouble(it) - measured.getDouble(it),
                gusts = gusts?.numberAt(end),
                uvIndex = uvIndexes?.numberAt(it),
            )
        }
    }

    private fun JSONArray.indices(): IntRange = 0 until length()

    /** A model can end before the last day does. */
    private fun IntRange.whereKnown(vararg values: JSONArray): List<Int> = filter { i -> values.none { it.isNull(i) } }

    private fun JSONArray.percentAt(index: Int): Int? = if (isNull(index)) null else getInt(index)

    private fun JSONArray.numberAt(index: Int): Double? = if (isNull(index)) null else getDouble(index)

    /** Null when it is on another date, which is how a sun that doesn't rise or set is told. */
    private fun JSONArray.timeOn(
        date: LocalDate,
        index: Int,
        clock: PlaceClock,
    ): LocalTime? =
        if (isNull(index)) {
            null
        } else {
            clock.read(getString(index)).takeIf { it.toLocalDate() == date }?.toLocalTime()
        }

    /** Every time in an answer is as far from UTC as the place is now, also those after its clocks change. */
    private class PlaceClock(
        root: JSONObject,
    ) {
        val zone: ZoneId = ZoneId.of(root.getString("timezone"))
        private val aheadOfUtc = Duration.ofMinutes(root.getLong("utc_offset_seconds") / 60)

        fun read(time: String): LocalDateTime =
            (LocalDateTime.parse(time).atZone(UTC).toInstant() - aheadOfUtc).atZone(zone).toLocalDateTime()

        private companion object {
            val UTC: ZoneId = ZoneId.of("UTC")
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
            val countryCode = city.text("country_code")
            val shortName = placeName(name, region, country, countryCode) ?: name
            City(
                place = Place(shortName, city.getDouble("latitude"), city.getDouble("longitude"), countryCode),
                fullName = joinName(name, region, country),
            )
        }
    }
}

/**
 * A search result. [fullName] is its address. Of a city, it also has the region, to tell those of the same name apart.
 */
data class City(
    val place: Place,
    val fullName: String,
)
