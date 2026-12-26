package vu.linh.weather

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Icon
import java.time.Duration
import java.time.Instant
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** How the moon looks from a place. */
data class Moon(
    /** How far it is on its way from new moon to new moon, in degrees. It is full at 180. */
    val angle: Double,
    /** Seen from the south of the world, it is upside down. */
    val isSouthern: Boolean,
) {
    fun draw(
        canvas: Canvas,
        spot: MoonSpot,
        color: Int,
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.save()
        if (isSouthern) canvas.rotate(180f, spot.x, spot.y)
        paint.color = color
        paint.alpha = SHADE
        canvas.drawCircle(spot.x, spot.y, spot.radius, paint)
        // Also makes it solid again.
        paint.color = color
        canvas.save()
        // From full to new moon, the other side is lit.
        if (angle > 180) canvas.scale(-1f, 1f, spot.x, spot.y)
        canvas.drawPath(litPart(spot), paint)
        canvas.restore()
        paint.color = SEA_COLOR
        for ((x, y, radius) in SEAS) {
            canvas.drawCircle(spot.x + x * spot.radius, spot.y + y * spot.radius, radius * spot.radius, paint)
        }
        canvas.restore()
    }

    /** Down the right edge, and back up along the edge of the shade, which is half an ellipse. */
    private fun litPart(spot: MoonSpot): Path {
        val shade = cos(Math.toRadians(angle))
        val width = (spot.radius * abs(shade)).toFloat()
        val top = spot.y - spot.radius
        val bottom = spot.y + spot.radius
        return Path().apply {
            arcTo(RectF(spot.x - spot.radius, top, spot.x + spot.radius, bottom), -90f, 180f)
            arcTo(RectF(spot.x - width, top, spot.x + width, bottom), 90f, if (shade > 0) -180f else 180f)
            close()
        }
    }

    companion object {
        /** Of 255: how much of the moon's color its dark part has. */
        private const val SHADE = 80

        /** The dark spots, which tell a full moon from a sun: how far right and down of the middle, and how large. */
        private val SEAS =
            listOf(Triple(-0.32f, -0.34f, 0.3f), Triple(0.36f, 0.02f, 0.2f), Triple(-0.2f, 0.45f, 0.17f))
        private const val SEA_COLOR = 0x24000000

        /** Noon of January 1, 2000, which astronomers count from. */
        private val EPOCH = Instant.parse("2000-01-01T12:00:00Z")

        /**
         * The angle of [Moon.angle] at [time], less than a degree off, which the moon moves in two hours.
         *
         * From Jean Meeus, "Astronomical Algorithms", chapter 48: the average angle between the moon and the sun, and how
         * the ellipses of their orbits change it.
         */
        fun angleAt(time: Instant): Double {
            val days = Duration.between(EPOCH, time).toMillis() / 86_400_000.0
            val average = 297.850 + 12.19074912 * days
            val sun = 357.529 + 0.98560028 * days
            val moon = 134.963 + 13.06499295 * days
            val angle =
                average + 6.289 * sine(moon) - 2.100 * sine(sun) + 1.274 * sine(2 * average - moon) +
                    0.658 * sine(2 * average) + 0.214 * sine(2 * moon) + 0.110 * sine(average)
            return angle.mod(360.0)
        }

        private fun sine(degrees: Double): Double = sin(Math.toRadians(degrees))
    }
}

/** Where a weather icon shows the moon, in units of which the icon has [ICON_SIZE], and the clouds in front of it. */
class MoonSpot(
    val x: Float,
    val y: Float,
    val radius: Float,
    val clouds: Int? = null,
    val lightClouds: Int? = null,
)

private const val ICON_SIZE = 48

/** The icon to show, at night with the [moon] of then. By day that is null. */
fun Condition.icon(
    context: Context,
    moon: Moon?,
    isOnLight: Boolean,
): Icon {
    if (moon == null ||
        moonSpot == null
    ) {
        return Icon.createWithResource(context, if (isOnLight) lightDayIcon else dayIcon)
    }
    val size = (ICON_SIZE * context.resources.displayMetrics.density).toInt()
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(size / ICON_SIZE.toFloat(), size / ICON_SIZE.toFloat())
    moon.draw(canvas, moonSpot, context.getColor(if (isOnLight) R.color.moon_light else R.color.moon))
    (if (isOnLight) moonSpot.lightClouds else moonSpot.clouds)?.let(context::getDrawable)?.run {
        setBounds(0, 0, ICON_SIZE, ICON_SIZE)
        draw(canvas)
    }
    return Icon.createWithBitmap(bitmap)
}
