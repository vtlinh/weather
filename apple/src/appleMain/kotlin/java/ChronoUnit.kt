@file:Suppress("PackageDirectoryMismatch")

package java.time.temporal

import kotlinx.datetime.daysUntil
import java.time.LocalDate

enum class ChronoUnit {
    HOURS,
    DAYS,
    ;

    fun between(
        start: LocalDate,
        end: LocalDate,
    ): Long {
        require(this == DAYS)
        return start.value.daysUntil(end.value).toLong()
    }
}
