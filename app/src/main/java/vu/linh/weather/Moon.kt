package vu.linh.weather

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.Drawable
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
    /** The part of [full], a picture of the full moon, that is lit, and the rest of it faintly. */
    fun draw(
        canvas: Canvas,
        spot: MoonSpot,
        full: Drawable,
    ) = canvas.turned(spot) {
        val size = spot.radius * ICON_SIZE / 2 / PICTURE_RADIUS
        full.setBounds(0, 0, FINE, FINE)

        fun drawFull(paint: Paint?) {
            saveLayer(null, paint)
            translate(spot.x - size, spot.y - size)
            scale(2 * size / FINE, 2 * size / FINE)
            full.draw(this)
        }
        withSave {
            drawFull(Paint().apply { alpha = SHADE })
        }
        withSave {
            val dark = litPart(spot).apply { fillType = Path.FillType.INVERSE_WINDING }
            saveLayer(null, null)
            withSave { drawFull(null) }
            drawPath(dark, cutter())
        }
    }

    /** The edge of the lit part, and that of the rest faintly. */
    fun draw(
        canvas: Canvas,
        spot: MoonSpot,
        line: MoonLine,
        color: Int,
    ) = canvas.turned(spot) {
        val inside = MoonSpot(spot.x, spot.y, spot.radius - line.width / 2)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = line.width
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = color
        paint.alpha = SHADE
        drawCircle(inside.x, inside.y, inside.radius, paint)
        // Also makes it solid again.
        paint.color = color
        val lit = litPart(inside)
        if (line.glows) {
            for (blur in listOf(4f, 1.5f)) {
                paint.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
                drawPath(lit, paint)
            }
            paint.maskFilter = null
        }
        drawPath(lit, paint)
        if (line.glows) {
            paint.strokeWidth = line.width * 0.4f
            paint.color = Color.WHITE
            drawPath(lit, paint)
        }
    }

    private fun Canvas.turned(
        spot: MoonSpot,
        draw: Canvas.() -> Unit,
    ) = withSave {
        if (isSouthern) rotate(180f, spot.x, spot.y)
        draw()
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
            // From full to new moon, the other side is lit.
            if (angle > 180) transform(Matrix().apply { setScale(-1f, 1f, spot.x, spot.y) })
        }
    }

    companion object {
        /** Of 255: how much of the moon's color its dark part has. */
        const val SHADE = 80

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

/** Where a weather icon shows the moon, in units of which the icon has [ICON_SIZE]. */
class MoonSpot(
    val x: Float,
    val y: Float,
    val radius: Float,
)

/** How an icon pack draws the moon as a line, [dark] on a dark widget and [light] on a light one. */
class MoonLine(
    val width: Float,
    val dark: Int,
    val light: Int,
    val glows: Boolean = false,
)

private const val ICON_SIZE = 48

/** Of the full moon in the packs' pictures of it, in the same units. */
private const val PICTURE_RADIUS = 23f

/** How many pixels a picture of the moon is drawn from, so that it stays sharp in units as large as an icon's. */
private const val FINE = 192

/** How many of its large pixels a pixelated icon has on each side. */
private const val PIXELS = 24

/** This moon as a part of an icon of [pack] that is made of [parts]. */
fun Moon.picture(
    context: Context,
    pack: IconPack,
    parts: List<IconPart>,
    isOnLight: Boolean,
): Icon {
    val isAlone = parts == listOf(IconPart.MOON)
    val spot = if (isAlone) MoonSpot(24f, 24f, radius = 17f) else MoonSpot(33.5f, 13.5f, radius = 10f)
    val size = (ICON_SIZE * context.resources.displayMetrics.density).toInt()
    val drawnSize = if (pack.isPixelated) PIXELS else size
    val bitmap = Bitmap.createBitmap(drawnSize, drawnSize, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(drawnSize / ICON_SIZE.toFloat(), drawnSize / ICON_SIZE.toFloat())
    val full = pack.pictures(context, IconPart.MOON, isOnLight).firstOrNull()?.loadDrawable(context)
    val line = pack.moonLine
    if (full != null) draw(canvas, spot, full)
    if (line != null) draw(canvas, spot, line, if (isOnLight) line.light else line.dark)
    if (pack.cutsWhatIsBehind) {
        val cloud =
            when {
                IconPart.CLOUD in parts -> R.drawable.icon_cut_cloud
                IconPart.POSSIBLE_CLOUD in parts -> R.drawable.icon_cut_high_cloud
                else -> null
            }
        cloud?.let(context::getDrawable)?.let { cut ->
            cut.setBounds(0, 0, ICON_SIZE, ICON_SIZE)
            canvas.withSave {
                saveLayer(null, cutter())
                cut.draw(this)
            }
        }
    }
    return Icon.createWithBitmap(if (pack.isPixelated) bitmap.enlarged(size) else bitmap)
}

/** Takes away what is where it draws. */
private fun cutter() =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        blendMode = BlendMode.DST_OUT
    }

/** With hard edges between its pixels, and none that is only half there. */
private fun Bitmap.enlarged(size: Int): Bitmap {
    for (x in 0 until width) {
        for (y in 0 until height) {
            val color = getPixel(x, y)
            val alpha =
                when (Color.alpha(color)) {
                    in 0..30 -> 0
                    in 0..170 -> Moon.SHADE
                    else -> 255
                }
            setPixel(x, y, color and 0xFFFFFF or (alpha shl 24))
        }
    }
    return Bitmap.createScaledBitmap(this, size, size, false)
}

private inline fun Canvas.withSave(draw: Canvas.() -> Unit) {
    val count = save()
    draw()
    restoreToCount(count)
}
