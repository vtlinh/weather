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

/** "3:07 PM", or "15:07". */
fun LocalTime.minuteText(context: Context): String = text(context, "h:mm a")

/** "Thu 3 PM", or "Thu 3:30 PM" for what isn't on the hour. */
fun LocalDateTime.dayAndTimeText(context: Context): String {
    val time = if (minute == 0) hourText(context) else toLocalTime().minuteText(context)
    return "${toLocalDate().weekdayText()} $time"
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
