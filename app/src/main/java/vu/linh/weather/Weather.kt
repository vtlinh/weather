package vu.linh.weather

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

data class Place(
    val name: String,
    val latitude: Double,
    val longitude: Double,
) {
    /** The state in the United States and the country elsewhere, as [placeName] writes them. */
    val area: String
        get() = name.substringAfterLast(", ")
}

data class Day(
    val date: LocalDate,
    val condition: Condition,
    /** Like all temperatures here in °C; [TemperatureUnit] makes them ready to show. */
    val high: Double,
    val low: Double,
    /** In percent, also for snow. Null when it isn't known. */
    val chanceOfRain: Int? = null,
)

data class Hour(
    /** The local time at the place. */
    val time: LocalDateTime,
    val condition: Condition,
    val isDay: Boolean,
    val temperature: Double,
    /** As in [Day]. */
    val chanceOfRain: Int? = null,
)

data class Weather(
    val temperature: Double,
    val condition: Condition,
    val isDay: Boolean,
    val zone: ZoneId,
    private val forecast: List<Day>,
    private val hours: List<Hour>,
) {
    /** With what a weather station sees now, when one does, in place of the model's estimate. */
    fun seenAs(observed: Condition?): Weather = if (observed == null) this else copy(condition = observed)

    /** With what was forecast for the hour of [now], or unchanged when the forecast doesn't reach it. */
    fun forecastFor(now: Instant): Weather {
        val current = now.atZone(zone).toLocalDateTime().truncatedTo(ChronoUnit.HOURS)
        val hour = hours.find { it.time == current } ?: return this
        return copy(temperature = hour.temperature, condition = hour.condition, isDay = hour.isDay)
    }

    /**
     * Up to [count] days from today on, in the place's own time zone. Fewer once the forecast runs out. Today's chance
     * of rain is only for the hours left.
     */
    fun daysFrom(
        now: Instant,
        count: Int,
    ): List<Day> {
        val current = now.atZone(zone).toLocalDateTime().truncatedTo(ChronoUnit.HOURS)
        val today = current.toLocalDate()
        val left = hours.filter { it.time >= current && it.time.toLocalDate() == today }
        val chance = left.mapNotNull(Hour::chanceOfRain).maxOrNull()
        return forecast.filter { it.date >= today }.take(count).map {
            if (it.date == today && chance != null) it.copy(chanceOfRain = chance) else it
        }
    }

    /** Up to [count] full hours, each [step] after the one before it, and the first [step] from the hour of [now]. */
    fun hoursFrom(
        now: Instant,
        count: Int,
        step: Int = 1,
    ): List<Hour> {
        val current = now.atZone(zone).toLocalDateTime()
        return hours.filter { it.time > current }.filterIndexed { index, _ -> (index + 1) % step == 0 }.take(count)
    }
}

enum class TemperatureUnit {
    CELSIUS,
    FAHRENHEIT,
    ;

    /** Whole degrees of this unit. */
    fun degrees(celsius: Double): Int = (if (this == CELSIUS) celsius else celsius * 9 / 5 + 32).roundToInt()
}

enum class Condition(
    val label: Int,
    val dayIcon: Int,
    val nightIcon: Int = dayIcon,
    val isWet: Boolean = false,
) {
    CLEAR(R.string.clear, R.drawable.weather_clear_day, R.drawable.weather_clear_night),
    PARTLY_CLOUDY(R.string.partly_cloudy, R.drawable.weather_partly_cloudy_day, R.drawable.weather_partly_cloudy_night),
    CLOUDY(R.string.cloudy, R.drawable.weather_cloudy),
    FOG(R.string.fog, R.drawable.weather_fog),
    LIGHT_RAIN(R.string.light_rain, R.drawable.weather_light_rain, isWet = true),
    RAIN(R.string.rain, R.drawable.weather_rain, isWet = true),
    SNOW(R.string.snow, R.drawable.weather_snow, isWet = true),
    THUNDERSTORM(R.string.thunderstorm, R.drawable.weather_thunderstorm, isWet = true),
    ;

    companion object {
        /** From a WMO weather code, as listed at https://open-meteo.com/en/docs. */
        fun of(wmoCode: Int): Condition =
            when (wmoCode) {
                0, 1 -> CLEAR
                2 -> PARTLY_CLOUDY
                45, 48 -> FOG
                in 51..57, 61, 66, 80 -> LIGHT_RAIN
                63, 65, 67, 81, 82 -> RAIN
                in 71..77, 85, 86 -> SNOW
                in 95..99 -> THUNDERSTORM
                else -> CLOUDY
            }

        fun ofClouds(percent: Int): Condition =
            when {
                percent < 25 -> CLEAR
                percent < 75 -> PARTLY_CLOUDY
                else -> CLOUDY
            }
    }
}
