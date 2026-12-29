package vu.linh.weather

import android.content.Context
import android.text.format.DateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** "3 PM", or "15:00" on a phone with 24 hours. */
fun LocalDateTime.hourText(context: Context): String = toLocalTime().text(context, "h a")

/** A chance of rain as [format] writes it. Empty for 0%, or when it isn't known. */
fun chanceText(
    context: Context,
    percent: Int?,
    format: Int = R.string.percent,
): String = if (percent == null || percent == 0) "" else context.getString(format, percent)

/** "3:07 PM", or "15:07". */
fun LocalTime.minuteText(context: Context): String = text(context, "h:mm a")

/** "3 PM", or "3:30 PM" for what isn't on the hour. */
private fun LocalDateTime.timeText(context: Context): String =
    if (minute == 0) hourText(context) else toLocalTime().minuteText(context)

/**
 * "3 PM" when it is [today], "3 PM tomorrow", or "3 PM Friday". A text that is still read after midnight can't say
 * "tomorrow", so without [saysTomorrow] it names that day too.
 */
fun LocalDateTime.timeAndDayText(
    context: Context,
    today: LocalDate,
    saysTomorrow: Boolean = true,
): String {
    val time = timeText(context)
    val date = toLocalDate()
    return when {
        date == today -> time
        saysTomorrow && date == today.plusDays(1) -> context.getString(R.string.time_tomorrow, time)
        else -> "$time ${dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())}"
    }
}

private fun LocalTime.text(
    context: Context,
    pattern: String,
): String = DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else pattern).format(this)

fun LocalDate.weekdayText(): String = dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())

fun TemperatureUnit.speedText(
    context: Context,
    kmPerHour: Double,
): String = context.getString(speedLabel, speed(kmPerHour))
