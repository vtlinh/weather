package vu.linh.weather

import android.location.Location
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

data class Place(
    val name: String,
    val latitude: Double,
    val longitude: Double,
    /** Two letters. Null when it isn't known, as of a place that a version up to 1.51 saved. */
    val countryCode: String? = null,
) {
    /** The state in the United States and the country elsewhere, as [placeName] writes them. */
    val area: String
        get() = name.substringAfterLast(", ")

    val isInUnitedStates: Boolean
        get() = countryCode == "US" || area in STATE_CODES.values

    fun metersTo(other: Place): Float = metersBetween(latitude, longitude, other.latitude, other.longitude)

    fun toJson(): JSONObject =
        JSONObject()
            .put("name", name)
            .put("latitude", latitude)
            .put("longitude", longitude)
            .put("country_code", countryCode)

    companion object {
        fun fromJson(json: JSONObject) =
            Place(
                json.getString("name"),
                json.getDouble("latitude"),
                json.getDouble("longitude"),
                json.text("country_code"),
            )
    }
}

fun metersBetween(
    latitude: Double,
    longitude: Double,
    otherLatitude: Double,
    otherLongitude: Double,
): Float {
    val meters = FloatArray(1)
    Location.distanceBetween(latitude, longitude, otherLatitude, otherLongitude, meters)
    return meters[0]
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
    /** At the place. Null when the sun doesn't rise or set then, or when that isn't known. */
    val sunrise: LocalTime? = null,
    val sunset: LocalTime? = null,
)

/** What the widget's line of hours shows side by side. */
sealed interface Moment {
    /** The local time at the place. */
    val time: LocalDateTime
}

data class SunEvent(
    override val time: LocalDateTime,
    val isSunrise: Boolean,
) : Moment

data class Hour(
    override val time: LocalDateTime,
    /** What is forecast. [Weather.shownDuring] is what to show. */
    val condition: Condition,
    /** What its clouds alone look like, whatever falls from them. */
    val dryCondition: Condition,
    val isDay: Boolean,
    val temperature: Double,
    /** As in [Day]. */
    val chanceOfRain: Int? = null,
    /** How many degrees warmer it feels than it is, whichever of the two [temperature] is. */
    val feltDifference: Double = 0.0,
    /** In km/h. Null when it isn't known, as with [uvIndex]. */
    val gusts: Double? = null,
    val uvIndex: Double? = null,
) : Moment {
    /** Wet, and more likely than not. A chance that isn't known counts as one. */
    val isLikelyWet: Boolean
        get() = condition.isWet && (chanceOfRain ?: 100) >= LIKELY

    /**
     * What is forecast, but not rain that a [chance] this low makes unlikely. Snow and storms stay, because not to be
     * ready for those costs more.
     */
    fun conditionAt(chance: Int?): Condition {
        val isRain = condition == Condition.LIGHT_RAIN || condition == Condition.RAIN
        return if (isRain && chance != null && chance < UNLIKELY) dryCondition else condition
    }
}

/** In percent, the lowest chance of rain or snow that counts as likely. */
private const val LIKELY = 50

/**
 * In percent. Below it, rain counts as unlikely: compared with the reports of about 100 airports, hardly any rain that
 * was forecast with a lower chance came.
 */
private const val UNLIKELY = 30

/** In °C. Up to here, what falls is mostly snow. */
private const val SNOW_TEMPERATURE = 1.0

/** Hours in a row of likely rain, snow or storm. A single dry one between them doesn't end it. */
data class WetSpell(
    val start: LocalDateTime,
    /** The first dry hour. */
    val end: LocalDateTime,
    val condition: Condition,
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
    /** Whether its temperatures are what they feel like. */
    val isFelt: Boolean = false,
    private val isSouthern: Boolean = false,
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
                        temperature = other.temperature + if (isFelt) hour.feltDifference else 0.0,
                        chanceOfRain = other.chanceOfRain ?: hour.chanceOfRain,
                    )
                },
        )
    }

    /** With what was forecast for the hour of [now], or unchanged when the forecast doesn't reach it. */
    fun forecastFor(now: Instant): Weather {
        val hour = hourAt(now) ?: return this
        val condition = hour.conditionAt(hour.chanceOfRain)
        return copy(temperature = hour.temperature, condition = condition, isDay = hour.isDay)
    }

    /** With the day or night of [now], which begin at any minute. Unchanged where the sun doesn't rise and set that day. */
    fun lightAt(now: Instant): Weather {
        val time = now.atZone(zone).toLocalDateTime()
        val day = forecast.find { it.date == time.toLocalDate() }
        val sunrise = day?.sunrise ?: return this
        val sunset = day.sunset ?: return this
        return copy(isDay = time.toLocalTime() >= sunrise && time.toLocalTime() < sunset)
    }

    /** The forecast for the hour of [now]. Null when it doesn't reach it. */
    fun hourAt(now: Instant): Hour? {
        val current = currentHour(now)
        return hours.find { it.time == current }
    }

    private fun currentHour(now: Instant): LocalDateTime =
        now.atZone(zone).toLocalDateTime().truncatedTo(ChronoUnit.HOURS)

    /**
     * The rain, snow and storms ahead that are likely and start while the person is awake. Of what starts in this hour,
     * only that at [MORNING], when the person has just got up.
     */
    fun wetSpellsAfter(now: Instant): List<WetSpell> {
        val current = currentHour(now)
        val wet = hours.filter(Hour::isLikelyWet)
        val spells = mutableListOf<MutableList<Hour>>()
        for (hour in wet.filter { it.time >= current }) {
            val last = spells.lastOrNull()
            val goesOn = last != null && hour.time <= last.last().time.plusHours(2)
            if (goesOn) last += hour else spells += mutableListOf(hour)
        }
        val hasBegun = current.hour != MORNING || wet.any { it.time == current.minusHours(1) }
        return spells.map(::spellOf).filter {
            isAwakeAt(it.start) && (it.start > current || !hasBegun)
        }
    }

    private fun spellOf(wet: List<Hour>): WetSpell {
        val storm = wet.find { it.condition == Condition.THUNDERSTORM }
        return WetSpell(wet.first().time, wet.last().time.plusHours(1), (storm ?: wet.first()).condition)
    }

    /**
     * Up to [count] days in the place's own time zone, fewer once the forecast runs out. Each sums up only the hours
     * that the person is awake: today those left until [BEDTIME]. After that it starts with the night, until [MORNING].
     */
    fun daysFrom(
        now: Instant,
        count: Int,
    ): List<Day> {
        val current = currentHour(now)
        val today = current.toLocalDate()
        if (isAwakeAt(current)) {
            return daytimesFrom(today, current).take(count)
        }
        val morning = (if (current.hour < MORNING) today else today.plusDays(1)).atTime(MORNING, 0)
        // An old forecast may lack the night's hours. Then today stays until midnight.
        val night = sumUp(current, morning) ?: return daytimesFrom(today, current).take(count)
        val sunrise = forecast.find { it.date == morning.toLocalDate() }?.sunrise
        val days = daytimesFrom(morning.toLocalDate(), morning)
        return (listOf(night.copy(isNight = true, sunrise = sunrise)) + days).take(count)
    }

    /** The hours of [date] from [MORNING] to [BEDTIME], the one that begins then included. */
    fun wakingHoursOf(date: LocalDate): List<Hour> =
        hours.filter { it.time.toLocalDate() == date && it.time.hour in MORNING..BEDTIME }

    private fun daytimesFrom(
        first: LocalDate,
        start: LocalDateTime,
    ): List<Day> =
        forecast.filter { it.date >= first }.map { day ->
            val dayStart = maxOf(start, day.date.atTime(MORNING, 0))
            sumUp(dayStart, day.date.atTime(BEDTIME, 0))?.copy(sunrise = day.sunrise, sunset = day.sunset) ?: day
        }

    /** What most of the hours from [start] until [end] are like, with their average chance of rain. Null when the forecast doesn't have them all. */
    private fun sumUp(
        start: LocalDateTime,
        end: LocalDateTime,
    ): Day? {
        val within = hours.filter { it.time >= start && it.time < end }
        if (within.firstOrNull()?.time != start || within.last().time != end.minusHours(1)) return null
        val chance =
            within
                .mapNotNull(Hour::chanceOfRain)
                .takeIf { it.isNotEmpty() }
                ?.average()
                ?.roundToInt()
        val hoursOf = within.groupingBy { it.conditionAt(chance) }.eachCount()
        // Of two that are as common, the worse one, which comes later in the list of them.
        val mostCommon = hoursOf.entries.maxWith(compareBy({ it.value }, { it.key })).key
        return Day(
            date = start.toLocalDate(),
            condition = mostCommon.withChance(chance, within.map(::measured).average()),
            high = within.maxOf(Hour::temperature),
            low = within.minOf(Hour::temperature),
            chanceOfRain = chance,
        )
    }

    /** The weather to show for [hour]: what is forecast, made to fit its chance of rain or snow. */
    fun shownDuring(hour: Hour): Condition =
        hour.conditionAt(hour.chanceOfRain).withChance(hour.chanceOfRain, measured(hour))

    private fun measured(hour: Hour): Double = hour.temperature - if (isFelt) hour.feltDifference else 0.0

    /** Up to [count] full hours, each [step] after the one before it, and the first [step] from the hour of [now]. */
    fun hoursFrom(
        now: Instant,
        count: Int,
        step: Int = 1,
    ): List<Hour> {
        val current = now.atZone(zone).toLocalDateTime()
        return hours.filter { it.time > current }.filterIndexed { index, _ -> (index + 1) % step == 0 }.take(count)
    }

    /** The [hoursFrom] now on, [withSun] with the sunrises and sunsets between them, unless they are too far apart for those. */
    fun timelineFrom(
        now: Instant,
        count: Int,
        step: Int,
        withSun: Boolean,
    ): List<Moment> {
        val hours = hoursFrom(now, count, step)
        if (!withSun || hours.isEmpty() || step > MAX_STEP_WITH_SUN) return hours
        val current = now.atZone(zone).toLocalDateTime()
        val sun =
            forecast.flatMap { day ->
                listOfNotNull(
                    day.sunrise?.let { SunEvent(day.date.atTime(it), isSunrise = true) },
                    day.sunset?.let { SunEvent(day.date.atTime(it), isSunrise = false) },
                )
            }
        return (hours + sun.filter { it.time > current && it.time < hours.last().time }).sortedBy(Moment::time)
    }

    /** The moon now, and null by day. */
    fun currentMoon(now: Instant): Moon? = if (isDay) null else moonAt(now)

    /** The moon of that night hour, and null by day. */
    fun moonDuring(hour: Hour): Moon? = if (hour.isDay) null else moonAt(hour.time.atZone(zone).toInstant())

    fun moonAt(time: Instant): Moon = Moon(Moon.angleAt(time), isSouthern)

    companion object {
        /** In hours. Further apart, there would be about as many sunrises and sunsets as hours. */
        private const val MAX_STEP_WITH_SUN = 6

        /** Hours of the day that the person gets up and goes to bed. */
        const val MORNING = 7
        private const val BEDTIME = 21

        /** Whether the person is, at this local time of the place. */
        fun isAwakeAt(time: LocalDateTime): Boolean = time.hour in MORNING until BEDTIME
    }
}

/** The person chooses between metric and imperial units, so speeds go with it: miles per hour with Fahrenheit. */
enum class TemperatureUnit(
    val speedLabel: Int,
    /** What the person can choose from for how many degrees are hot, and what counts until then. */
    val hotChoices: IntProgression,
    val standardHot: Int,
    /** How many degrees below that a sunny hour begins to look hotter. */
    val warming: Int,
) {
    CELSIUS(R.string.km_per_hour, 20..45 step 5, standardHot = 30, warming = 10),
    FAHRENHEIT(R.string.miles_per_hour, 70..115 step 5, standardHot = 90, warming = 20),
    ;

    /** Whole degrees of this unit. */
    fun degrees(celsius: Double): Int = (if (this == CELSIUS) celsius else celsius * 9 / 5 + 32).roundToInt()

    /** Whole [speedLabel]. */
    fun speed(kmPerHour: Double): Int = (if (this == CELSIUS) kmPerHour else kmPerHour / 1.609344).roundToInt()
}

/** What the weather can be like. IconPack.kt says how each looks. */
enum class Condition(
    val label: Int,
    val isWet: Boolean = false,
) {
    CLEAR(R.string.clear),
    PARTLY_CLOUDY(R.string.partly_cloudy),
    CLOUDY(R.string.cloudy),
    FOG(R.string.fog),

    /** Only [withChance] makes this and [POSSIBLE_SNOW]. Neither is wet, because nothing is forecast to fall. */
    POSSIBLE_RAIN(R.string.possible_rain),
    POSSIBLE_SNOW(R.string.possible_snow),
    LIGHT_RAIN(R.string.light_rain, isWet = true),
    RAIN(R.string.rain, isWet = true),
    SNOW(R.string.snow, isWet = true),
    THUNDERSTORM(R.string.thunderstorm, isWet = true),
    ;

    /**
     * This weather, or what to show in its place when it is dry but the [chance] of rain or snow is high. The sun or moon
     * still shows then. An overcast sky hides it, so that looks like light rain or snow. Fog stays, because it matters
     * more to someone on the way.
     */
    fun withChance(
        chance: Int?,
        celsius: Double,
    ): Condition {
        val isSnow = celsius <= SNOW_TEMPERATURE
        return when {
            chance == null || chance < LIKELY -> this
            this == CLEAR || this == PARTLY_CLOUDY -> if (isSnow) POSSIBLE_SNOW else POSSIBLE_RAIN
            this == CLOUDY -> if (isSnow) SNOW else LIGHT_RAIN
            else -> this
        }
    }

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
