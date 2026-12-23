package vu.linh.weather

import org.json.JSONArray
import org.json.JSONObject
import java.time.DateTimeException
import java.time.OffsetDateTime
import java.util.Locale

/**
 * The hourly forecast of the US National Weather Service, for squares of 2.5 km. Free and without a key, only for the
 * United States and a week ahead.
 */
object WeatherGov {
    /** What answers with the square that [place] is in. The squares can change, so it is asked every time. */
    fun squareUrl(place: Place): String =
        "https://api.weather.gov/points/%.3f,%.3f".format(Locale.ROOT, place.latitude, place.longitude)

    fun hoursUrl(square: String): String = JSONObject(square).getJSONObject("properties").getString("forecastHourly")

    /** [json] with only what [parseHours] reads, a fraction of its size. */
    fun trim(json: String): String {
        val trimmed = JSONArray()
        for (period in periodsIn(json)) {
            trimmed.put(JSONObject().apply { KEYS.forEach { put(it, period.opt(it)) } })
        }
        return JSONObject().put("properties", JSONObject().put("periods", trimmed)).toString()
    }

    /** Throws [org.json.JSONException] for anything but an hourly forecast. */
    fun parseHours(json: String): List<BetterHour> =
        periodsIn(json).map {
            val temperature = it.getDouble("temperature")
            BetterHour(
                time = localTimeOf(it.getString("startTime")),
                condition = conditionOf(it.getString("shortForecast")),
                temperature = if (it.getString("temperatureUnit") == "F") (temperature - 32) * 5 / 9 else temperature,
                chanceOfRain =
                    it
                        .optJSONObject("probabilityOfPrecipitation")
                        ?.takeUnless { chance ->
                            chance.isNull("value")
                        }?.getInt("value"),
            )
        }

    private val KEYS =
        listOf("startTime", "temperature", "temperatureUnit", "shortForecast", "probabilityOfPrecipitation")

    private fun periodsIn(json: String): List<JSONObject> {
        val periods = JSONObject(json).getJSONObject("properties").getJSONArray("periods")
        return List(periods.length(), periods::getJSONObject)
    }

    private fun localTimeOf(time: String) =
        try {
            OffsetDateTime.parse(time).toLocalDateTime()
        } catch (e: DateTimeException) {
            throw org.json.JSONException("Unknown time in the forecast", e)
        }

    /** From words such as "Slight Chance Light Rain". Null for those without an icon here, such as "Haze". */
    fun conditionOf(words: String): Condition? {
        fun says(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(words)
        return when {
            says("thunder|t-storm") -> {
                Condition.THUNDERSTORM
            }

            says("snow|sleet|flurries|wintry|blizzard|\\bice\\b") -> {
                Condition.SNOW
            }

            says("drizzle|sprinkles") -> {
                Condition.LIGHT_RAIN
            }

            says("rain|showers") -> {
                if (says(
                        "light|chance|isolated|scattered|intermittent|periods",
                    )
                ) {
                    Condition.LIGHT_RAIN
                } else {
                    Condition.RAIN
                }
            }

            says("fog") -> {
                Condition.FOG
            }

            says("partly") -> {
                Condition.PARTLY_CLOUDY
            }

            says("cloudy|overcast") -> {
                Condition.CLOUDY
            }

            says("sunny|clear|fair") -> {
                Condition.CLEAR
            }

            else -> {
                null
            }
        }
    }
}
