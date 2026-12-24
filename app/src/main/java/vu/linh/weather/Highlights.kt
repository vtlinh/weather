package vu.linh.weather

import android.content.Context
import java.time.Instant
import kotlin.math.abs
import kotlin.math.roundToInt

/** Gusts from here on bend umbrellas, in km/h. */
private const val STRONG_GUSTS = 50.0

/** What the World Health Organization calls high. */
private const val HIGH_UV = 6

/** In °C. */
private const val FEELS_DIFFERENT = 4.0

/** What is unusual about this weather, which is that of [now], the most important first. */
fun Weather.highlights(
    context: Context,
    now: Instant,
    unit: TemperatureUnit,
): List<String> {
    val hour = hourAt(now) ?: return emptyList()
    return listOfNotNull(
        hour.gusts?.takeIf { it >= STRONG_GUSTS }?.let {
            context.getString(
                R.string.gusts,
                unit.speedText(context, it),
            )
        },
        hour.feltDifference.takeIf { !isFelt && abs(it) >= FEELS_DIFFERENT }?.let {
            context.getString(R.string.feels_like_now, unit.degrees(temperature + it))
        },
        hour.uvIndex
            ?.roundToInt()
            ?.takeIf { it >= HIGH_UV }
            ?.let { context.getString(R.string.uv, it) },
    )
}
