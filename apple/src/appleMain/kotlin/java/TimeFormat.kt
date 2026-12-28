@file:Suppress("PackageDirectoryMismatch")

package java.time.format

import kotlinx.datetime.format.DateTimeComponents
import kotlinx.datetime.format.DateTimeFormat
import kotlinx.datetime.number
import platform.Foundation.NSCalendar
import platform.Foundation.NSCalendarIdentifierGregorian
import platform.Foundation.NSDateComponents
import platform.Foundation.NSDateFormatter
import java.time.LocalDate
import java.time.LocalTime

enum class TextStyle {
    SHORT,
    FULL,
}

class DateTimeFormatter private constructor(
    private val pattern: String?,
    internal val components: DateTimeFormat<DateTimeComponents>?,
) {
    fun format(time: LocalTime): String =
        write(
            NSDateComponents().apply {
                // Any day whose clock isn't changed.
                year = 2000
                month = 1
                day = 1
                hour = time.value.hour.toLong()
                minute = time.value.minute.toLong()
            },
        )

    fun format(date: LocalDate): String =
        write(
            NSDateComponents().apply {
                year = date.value.year.toLong()
                month =
                    date.value.month.number
                        .toLong()
                day = date.value.day.toLong()
                hour = 12
            },
        )

    private fun write(parts: NSDateComponents): String {
        val calendar = checkNotNull(NSCalendar.calendarWithIdentifier(NSCalendarIdentifierGregorian))
        val formatter = NSDateFormatter()
        formatter.dateFormat = checkNotNull(pattern) { "Only reads" }
        return formatter.stringFromDate(checkNotNull(calendar.dateFromComponents(parts)))
    }

    companion object {
        fun ofPattern(pattern: String) = DateTimeFormatter(pattern, null)

        val ISO_OFFSET_DATE_TIME = DateTimeFormatter(null, DateTimeComponents.Formats.ISO_DATE_TIME_OFFSET)
        val RFC_1123_DATE_TIME = DateTimeFormatter(null, DateTimeComponents.Formats.RFC_1123)
    }
}
