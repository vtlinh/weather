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

    val isInUnitedStates: Boolean
        get() = area in STATE_CODES.values
}

data class Day(
    val date: LocalDate,
    val condition: Condition,
    /** Like all temperatures here in °C; [TemperatureUnit] makes them ready to show. */
    val high: Double,
    val low: Double,
    /** In percent, also for snow. Null when it isn't known. */
    val chanceOfRain: Int? = null,
    /** Whether it is the night that begins on [date] or, after midnight, began the evening before. */
    val isNight: Boolean = false,
)

data class Hour(
    /** The local time at the place. */
    val time: LocalDateTime,
    val condition: Condition,
    val isDay: Boolean,
    val temperature: Double,
    /** As in [Day]. */
    val chanceOfRain: Int? = null,
    /** How many degrees above the measured temperature [temperature] is, because it feels like it. */
    val feltDifference: Double = 0.0,
)

/** An hour of another forecast, with what that knows of it. Its [temperature] is the measured one. */
data class BetterHour(
    val time: LocalDateTime,
    val condition: Condition?,
    val temperature: Double,
    val chanceOfRain: Int?,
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

    /** With the hours of a better forecast in place of its own. The others stay. */
    fun with(better: List<BetterHour>): Weather {
        val byTime = better.associateBy(BetterHour::time)
        return copy(
            hours =
                hours.map { hour ->
                    val other = byTime[hour.time] ?: return@map hour
                    hour.copy(
                        condition = other.condition ?: hour.condition,
                        temperature = other.temperature + hour.feltDifference,
                        chanceOfRain = other.chanceOfRain ?: hour.chanceOfRain,
                    )
                },
        )
    }

    /** With what was forecast for the hour of [now], or unchanged when the forecast doesn't reach it. */
    fun forecastFor(now: Instant): Weather {
        val current = now.atZone(zone).toLocalDateTime().truncatedTo(ChronoUnit.HOURS)
        val hour = hours.find { it.time == current } ?: return this
        return copy(temperature = hour.temperature, condition = hour.condition, isDay = hour.isDay)
    }

    /**
     * Up to [count] days in the place's own time zone, fewer once the forecast runs out. Each sums up only the hours
     * that the person is awake: today those left until [BEDTIME]. After that it starts with the night, until [MORNING].
     */
    fun daysFrom(
        now: Instant,
        count: Int,
    ): List<Day> {
        val current = now.atZone(zone).toLocalDateTime().truncatedTo(ChronoUnit.HOURS)
        val today = current.toLocalDate()
        if (current.hour in MORNING until BEDTIME) {
            return daytimesFrom(today, current).take(count)
        }
        val morning = (if (current.hour < MORNING) today else today.plusDays(1)).atTime(MORNING, 0)
        // An old forecast may lack the night's hours. Then today stays until midnight.
        val night = sumUp(current, morning) ?: return daytimesFrom(today, current).take(count)
        return (listOf(night.copy(isNight = true)) + daytimesFrom(morning.toLocalDate(), morning)).take(count)
    }

    private fun daytimesFrom(
        first: LocalDate,
        start: LocalDateTime,
    ): List<Day> =
        forecast.filter { it.date >= first }.map { day ->
            val dayStart = maxOf(start, day.date.atTime(MORNING, 0))
            sumUp(dayStart, day.date.atTime(BEDTIME, 0)) ?: day
        }

    /** What most of the hours from [start] until [end] are like, with their average chance of rain. Null when the forecast doesn't have them all. */
    private fun sumUp(
        start: LocalDateTime,
        end: LocalDateTime,
    ): Day? {
        val within = hours.filter { it.time >= start && it.time < end }
        if (within.firstOrNull()?.time != start || within.last().time != end.minusHours(1)) return null
        val hoursOf = within.groupingBy(Hour::condition).eachCount()
        return Day(
            date = start.toLocalDate(),
            // Of two that are as common, the worse one, which comes later in the list of them.
            condition = hoursOf.entries.maxWith(compareBy({ it.value }, { it.key })).key,
            high = within.maxOf(Hour::temperature),
            low = within.minOf(Hour::temperature),
            chanceOfRain =
                within
                    .mapNotNull(Hour::chanceOfRain)
                    .takeIf { it.isNotEmpty() }
                    ?.average()
                    ?.roundToInt(),
        )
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

    private companion object {
        /** Hours of the day that the person gets up and goes to bed. */
        const val MORNING = 7
        const val BEDTIME = 21
    }
}

enum class TemperatureUnit {
    CELSIUS,
    FAHRENHEIT,
    ;

    /** Whole degrees of this unit. */
    fun degrees(celsius: Double): Int = (if (this == CELSIUS) celsius else celsius * 9 / 5 + 32).roundToInt()
}

/** The icons for a light background are the same with darker clouds and a darker moon. */
enum class Condition(
    val label: Int,
    val dayIcon: Int,
    val lightDayIcon: Int,
    val nightIcon: Int = dayIcon,
    val lightNightIcon: Int = lightDayIcon,
    val isWet: Boolean = false,
) {
    CLEAR(
        R.string.clear,
        R.drawable.weather_clear_day,
        R.drawable.weather_clear_day,
        R.drawable.weather_clear_night,
        R.drawable.weather_on_light_clear_night,
    ),
    PARTLY_CLOUDY(
        R.string.partly_cloudy,
        R.drawable.weather_partly_cloudy_day,
        R.drawable.weather_on_light_partly_cloudy_day,
        R.drawable.weather_partly_cloudy_night,
        R.drawable.weather_on_light_partly_cloudy_night,
    ),
    CLOUDY(R.string.cloudy, R.drawable.weather_cloudy, R.drawable.weather_on_light_cloudy),
    FOG(R.string.fog, R.drawable.weather_fog, R.drawable.weather_on_light_fog),
    LIGHT_RAIN(
        R.string.light_rain,
        R.drawable.weather_light_rain,
        R.drawable.weather_on_light_light_rain,
        isWet = true,
    ),
    RAIN(R.string.rain, R.drawable.weather_rain, R.drawable.weather_on_light_rain, isWet = true),
    SNOW(R.string.snow, R.drawable.weather_snow, R.drawable.weather_on_light_snow, isWet = true),
    THUNDERSTORM(
        R.string.thunderstorm,
        R.drawable.weather_thunderstorm,
        R.drawable.weather_on_light_thunderstorm,
        isWet = true,
    ),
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
