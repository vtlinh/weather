@file:Suppress("PackageDirectoryMismatch", "UNUSED_PARAMETER")

package android.text.format

import android.content.Context
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSLocale
import platform.Foundation.currentLocale
import java.util.Date
import java.util.Locale

object DateFormat {
    fun is24HourFormat(context: Context): Boolean = "a" !in getBestDateTimePattern(Locale.getDefault(), "j")

    fun getBestDateTimePattern(
        locale: Locale,
        parts: String,
    ): String = NSDateFormatter.dateFormatFromTemplate(parts, 0u, locale.value) ?: parts

    fun getTimeFormat(context: Context) = TimeFormat()
}

class TimeFormat internal constructor() {
    fun format(date: Date): String {
        val formatter = NSDateFormatter()
        formatter.locale = NSLocale.currentLocale
        formatter.dateStyle = NSDateFormatterNoStyle
        formatter.timeStyle = NSDateFormatterShortStyle
        return formatter.stringFromDate(date.value)
    }
}
