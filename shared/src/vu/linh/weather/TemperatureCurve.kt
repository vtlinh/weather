package vu.linh.weather

import android.animation.ArgbEvaluator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.Shader
import kotlin.math.roundToInt

/**
 * The line through the temperatures of the hours, as [points] has them for each column. It is null where the sun rises
 * or sets, which the line passes by.
 *
 * The app doesn't know the widget's size, so the launcher stretches a picture of the line to fit, while the dots on it are
 * views of their own that stay round. Both share out the height as widget_hour.xml does.
 */
class TemperatureCurve(
    private val points: List<Point?>,
) {
    data class Point(
        val degrees: Int,
        val color: Int,
        /** From 0, where nothing would be left of the color, to 1. */
        val strength: Float = 1f,
    )

    private val high = points.filterNotNull().maxOfOrNull(Point::degrees) ?: 0
    private val low = points.filterNotNull().minOfOrNull(Point::degrees) ?: 0

    /** How far below the highest place on the curve a [temperature] of it is, up to [MAX_DEPTH]. */
    fun depthOf(temperature: Int): Int {
        val belowMiddle = (high + low) / 2.0 - temperature
        return ((0.5 + belowMiddle / maxOf(high - low, LEAST_RANGE)) * MAX_DEPTH).roundToInt()
    }

    /**
     * Needs at least one point. It is [width] dp wide and [thickness] dp thick, for columns of [columnWeight] with [gaps]
     * of 1 between them.
     */
    fun draw(
        context: Context,
        width: Float,
        thickness: Float,
        columnWeight: Int,
        gaps: Int,
        isOnLight: Boolean,
    ): Bitmap {
        val density = context.resources.displayMetrics.density
        val bitmap =
            Bitmap.createBitmap((width * density).toInt(), (HEIGHT * density).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(density, density)

        val allWeights = points.size * columnWeight + (points.size - 1) * gaps

        fun middleOf(column: Int) = width * (column * (columnWeight + gaps) + columnWeight / 2f) / allWeights

        val hours = points.withIndex().mapNotNull { (column, point) -> point?.let { column to it } }
        val dots = hours.map { (column, point) -> PointF(middleOf(column), depthOf(point.degrees) + DOT / 2) }
        val path = Path()
        path.moveTo(0f, dots.first().y)
        path.lineTo(dots.first().x, dots.first().y)
        dots.zipWithNext { from, to ->
            // Level at every dot, so that the line never goes above or below them.
            val between = (from.x + to.x) / 2
            path.cubicTo(between, from.y, between, to.y, to.x, to.y)
        }
        path.lineTo(width, dots.last().y)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Paint.Style.STROKE
        val xs = dots.map(PointF::x)
        val colors = hours.map { (_, point) -> point.color }

        // The edge is what the wider line below leaves in view.
        paint.strokeWidth = thickness
        paint.shader = gradient(width, xs, colors.map { edgeOf(it, isOnLight) })
        canvas.drawPath(path, paint)
        paint.strokeWidth = thickness * CORE
        paint.shader = gradient(width, xs, colors)
        canvas.drawPath(path, paint)

        // Both get weaker together, and fade out at both ends.
        val fade = middleOf(0)
        val strengths = hours.map { (_, point) -> Color.argb(point.strength, 1f, 1f, 1f) }
        val ends = listOf(Color.TRANSPARENT)
        val inner = listOf(strengths.first()) + strengths + strengths.last()
        val mask = Paint()
        mask.blendMode = BlendMode.DST_IN
        mask.shader = gradient(width, listOf(0f, fade) + xs + listOf(width - fade, width), ends + inner + ends)
        canvas.drawRect(0f, 0f, width, HEIGHT, mask)
        return bitmap
    }

    /** With each of [colors] at its place in [xs], and the same before the first and after the last. */
    private fun gradient(
        width: Float,
        xs: List<Float>,
        colors: List<Int>,
    ): LinearGradient {
        val stops =
            buildList {
                add(0f to colors.first())
                xs.zip(colors).zipWithNext { (from, color), (to, nextColor) ->
                    for (step in 0..BLEND_STEPS) {
                        val way = step / BLEND_STEPS.toFloat()
                        // Slow at both dots, so that each has its own color around it.
                        val share = way * way * (3 - 2 * way)
                        add(from + (to - from) * way to blend(share, color, nextColor))
                    }
                }
                add(width to colors.last())
            }
        return LinearGradient(
            0f,
            0f,
            width,
            0f,
            stops.map { (_, color) -> color }.toIntArray(),
            stops.map { (x, _) -> x / width }.toFloatArray(),
            Shader.TileMode.CLAMP,
        )
    }

    private companion object {
        /** The weights in widget_hour.xml: of all that the curve and its temperatures take, and of a dot. */
        const val HEIGHT = 34f
        const val DOT = 6f

        /** What the dot and the temperature below it leave of [HEIGHT]. */
        const val MAX_DEPTH = 12

        /** Fewer degrees between the highest and the lowest temperature look as small as they are. */
        const val LEAST_RANGE = 5

        /** How much of the line's thickness its edges leave. */
        const val CORE = 0.6f

        /** How many straight parts make up the smooth change from one color to the next. */
        const val BLEND_STEPS = 8
    }
}

/**
 * What to draw around a line of this [color], so that the background doesn't hide it: a lighter one on a dark widget and a
 * darker one on a light widget. It is the same color when that stands out by itself.
 */
private fun edgeOf(
    color: Int,
    isOnLight: Boolean,
): Int {
    val background = if (isOnLight) Color.WHITE else Color.BLACK
    val opposite = if (isOnLight) Color.BLACK else Color.WHITE
    // Skies and dark colors behind it are brighter than black, so that it takes more there.
    val least = if (isOnLight) 4f else 8f
    return (0..10).map { blend(it / 10f, color, opposite) }.first { contrast(it, background) >= least }
}

/** From 1 for two colors that are as bright, to 21 for black and white. */
fun contrast(
    one: Int,
    other: Int,
): Float {
    val (dark, light) = listOf(Color.luminance(one), Color.luminance(other)).sorted()
    return (light + 0.05f) / (dark + 0.05f)
}

/** [share] of the way from the color [from] to the color [to], as light mixes, which keeps it bright on the way. */
private fun blend(
    share: Float,
    from: Int,
    to: Int,
): Int = ArgbEvaluator().evaluate(share, from, to) as Int
