// The parts of Java's calendar that the shared code uses, on top of Kotlin's own.
@file:Suppress("PackageDirectoryMismatch")

package java.time

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.TimeZoneContext
import kotlinx.datetime.TransitionHandler
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import platform.Foundation.NSCalendar
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration as KotlinDuration
import kotlin.time.Instant as KotlinInstant
import kotlinx.datetime.LocalDate as KotlinDate
import kotlinx.datetime.LocalDateTime as KotlinDateTime
import kotlinx.datetime.LocalTime as KotlinTime

open class DateTimeException(
    message: String?,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/** Kotlin throws another exception for a text that is no date or time. */
private fun <T> read(parse: () -> T): T =
    try {
        parse()
    } catch (e: IllegalArgumentException) {
        throw DateTimeException(e.message, e)
    }

data class Duration(
    internal val value: KotlinDuration,
) : Comparable<Duration> {
    operator fun plus(other: Duration) = Duration(value + other.value)

    override fun compareTo(other: Duration): Int = value.compareTo(other.value)

    fun toMinutes(): Long = value.inWholeMinutes

    fun toMillis(): Long = value.inWholeMilliseconds

    fun toNanos(): Long = value.inWholeNanoseconds

    companion object {
        val ZERO = Duration(KotlinDuration.ZERO)

        fun ofMinutes(minutes: Long) = Duration(minutes.minutes)

        fun ofHours(hours: Long) = Duration(hours.hours)

        fun ofDays(days: Long) = Duration(days.days)

        fun between(
            start: Instant,
            end: Instant,
        ) = Duration(end.value - start.value)
    }
}

data class Instant(
    internal val value: KotlinInstant,
) : Comparable<Instant> {
    operator fun plus(duration: Duration) = Instant(value + duration.value)

    operator fun minus(duration: Duration) = Instant(value - duration.value)

    override fun compareTo(other: Instant): Int = value.compareTo(other.value)

    fun toEpochMilli(): Long = value.toEpochMilliseconds()

    fun atZone(zone: ZoneId) = ZonedDateTime(LocalDateTime(value.toLocalDateTime(zone.value)), zone, this)

    companion object {
        fun now() = Instant(Clock.System.now())

        fun ofEpochMilli(milliseconds: Long) = Instant(KotlinInstant.fromEpochMilliseconds(milliseconds))

        fun ofEpochSecond(seconds: Long) = Instant(KotlinInstant.fromEpochSeconds(seconds))

        fun parse(text: String) = read { Instant(KotlinInstant.parse(text)) }
    }
}

data class ZoneId(
    internal val value: TimeZone,
) {
    companion object {
        fun of(id: String) = read { ZoneId(TimeZoneContext.System.get(id)) }

        fun systemDefault() = ZoneId(TimeZoneContext.System.currentTimeZone())
    }
}

class ZonedDateTime internal constructor(
    private val local: LocalDateTime,
    private val zone: ZoneId,
    private val instant: Instant,
) {
    fun toInstant() = instant

    fun toLocalDateTime() = local

    fun toLocalDate() = local.toLocalDate()

    fun truncatedTo(unit: ChronoUnit) = local.truncatedTo(unit).atZone(zone)
}

class OffsetDateTime private constructor(
    private val local: LocalDateTime,
    private val instant: Instant,
) {
    fun toInstant() = instant

    fun toLocalDateTime() = local

    companion object {
        fun parse(
            text: String,
            format: DateTimeFormatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME,
        ) = read {
            val parts = checkNotNull(format.components) { "Only writes" }.parse(text)
            OffsetDateTime(LocalDateTime(parts.toLocalDateTime()), Instant(parts.toInstantUsingOffset()))
        }
    }
}

enum class DayOfWeek {
    MONDAY,
    TUESDAY,
    WEDNESDAY,
    THURSDAY,
    FRIDAY,
    SATURDAY,
    SUNDAY,
    ;

    fun getDisplayName(
        style: TextStyle,
        locale: Locale,
    ): String {
        val calendar = NSCalendar.currentCalendar.also { it.locale = locale.value }
        val names = if (style == TextStyle.SHORT) calendar.shortWeekdaySymbols else calendar.weekdaySymbols
        // Apple's weeks begin with Sunday.
        return names[(ordinal + 1) % 7] as String
    }
}

data class LocalDate(
    internal val value: KotlinDate,
) : Comparable<LocalDate> {
    val dayOfWeek get() = DayOfWeek.entries[value.dayOfWeek.isoDayNumber - 1]

    override fun compareTo(other: LocalDate): Int = value.compareTo(other.value)

    override fun toString() = value.toString()

    fun plusDays(days: Long) = LocalDate(value.plus(days, DateTimeUnit.DAY))

    fun atTime(time: LocalTime) = LocalDateTime(KotlinDateTime(value, time.value))

    fun atTime(
        hour: Int,
        minute: Int,
    ) = atTime(LocalTime(KotlinTime(hour, minute)))

    companion object {
        fun parse(text: String) = read { LocalDate(KotlinDate.parse(text)) }
    }
}

data class LocalTime(
    internal val value: KotlinTime,
) : Comparable<LocalTime> {
    override fun compareTo(other: LocalTime): Int = value.compareTo(other.value)
}

data class LocalDateTime(
    internal val value: KotlinDateTime,
) : Comparable<LocalDateTime> {
    val hour get() = value.hour
    val minute get() = value.minute
    val dayOfWeek get() = toLocalDate().dayOfWeek

    override fun compareTo(other: LocalDateTime): Int = value.compareTo(other.value)

    fun toLocalDate() = LocalDate(value.date)

    fun toLocalTime() = LocalTime(value.time)

    fun plusHours(hours: Long): LocalDateTime {
        // On a calendar without summer time, as Java counts.
        val later = value.toInstant(TimeZone.UTC) + hours.hours
        return LocalDateTime(later.toLocalDateTime(TimeZone.UTC))
    }

    fun minusHours(hours: Long) = plusHours(-hours)

    fun truncatedTo(unit: ChronoUnit): LocalDateTime {
        require(unit == ChronoUnit.HOURS)
        return toLocalDate().atTime(hour, 0)
    }

    fun atZone(zone: ZoneId) =
        ZonedDateTime(this, zone, Instant(value.toInstant(zone.value, TransitionHandler.USE_OFFSET_BEFORE)))

    companion object {
        fun parse(text: String) = read { LocalDateTime(KotlinDateTime.parse(text)) }
    }
}
