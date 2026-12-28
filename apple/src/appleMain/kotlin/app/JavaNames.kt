// What every Java program knows without an import, for the shared code.
package vu.linh.weather

import android.content.fillIn
import java.util.Locale
import kotlin.math.PI
import kotlin.time.TimeSource

internal object Math {
    fun toRadians(degrees: Double): Double = degrees * PI / 180
}

internal object System {
    private val start = TimeSource.Monotonic.markNow()

    fun nanoTime(): Long = start.elapsedNow().inWholeNanoseconds
}

/** Nothing here runs at once: [WeatherApp] does one thing after the other. */
internal annotation class Synchronized

internal fun String.toByteArray(): ByteArray = encodeToByteArray()

/** Always as in English, which the web addresses that need this are written in. */
@Suppress("UNUSED_PARAMETER")
internal fun String.format(
    locale: Locale,
    vararg values: Any?,
): String = fillIn(this, values)
