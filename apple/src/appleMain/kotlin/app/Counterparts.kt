// The Mac's own versions of what the shared code leaves to the app around it.
package vu.linh.weather

import android.content.Context
import java.time.Duration

/** Only on what the app itself shows, because nothing can move in Apple's widgets. */
fun mayMove(context: Context): Boolean = context.mayMove

/** The app around it draws the widgets anew when an update is done. */
@Suppress("UNUSED_PARAMETER")
object WeatherWidget {
    fun redrawAll(
        context: Context,
        isRefreshing: Boolean = false,
    ) = Unit
}

/** [WeatherApp] is only ever asked for one thing at a time. */
@Suppress("UNUSED_PARAMETER")
class OneAtATime(
    limit: Duration,
) {
    val isRunning = false

    fun run(
        subject: Any?,
        work: () -> Boolean,
    ): Boolean = work()

    fun stop() = Unit
}

/** The Mac says by itself where it is: see [WeatherApp.moveTo]. */
@Suppress("UNUSED_PARAMETER")
class PhoneLocation(
    context: Context,
    get: (String) -> String,
) {
    fun find(): Place? = null
}

@Suppress("UNUSED_PARAMETER")
object GpsListener {
    fun stop(context: Context) = Unit
}
