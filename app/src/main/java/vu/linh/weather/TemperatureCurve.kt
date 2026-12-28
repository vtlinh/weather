package vu.linh.weather

import android.animation.ArgbEvaluator
import android.content.Context
import android.graphics.Bitmap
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
        val color: LineColor,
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
        val colors = hours.map { (_, point) -> if (isOnLight) point.color.light else point.color.dark }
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
        paint.strokeWidth = thickness
        // It fades out at both ends.
        val fade = middleOf(0)
        val stops =
            buildList {
                add(0f to colors.first().withoutAlpha())
                add(fade to colors.first())
                dots.zip(colors).zipWithNext { (from, color), (to, nextColor) ->
                    for (step in 0..BLEND_STEPS) {
                        val way = step / BLEND_STEPS.toFloat()
                        // Slow at both dots, so that each has its own color around it.
                        val share = way * way * (3 - 2 * way)
                        add(from.x + (to.x - from.x) * way to blend(share, color, nextColor))
                    }
                }
                add(width - fade to colors.last())
                add(width to colors.last().withoutAlpha())
            }
        paint.shader =
            LinearGradient(
                0f,
                0f,
                width,
                0f,
                stops.map { (_, color) -> color }.toIntArray(),
                stops.map { (x, _) -> x / width }.toFloatArray(),
                Shader.TileMode.CLAMP,
            )
        canvas.drawPath(path, paint)
        return bitmap
    }

    private companion object {
        /** The weights in widget_hour.xml: of all that the curve and its temperatures take, and of a dot. */
        const val HEIGHT = 34f
        const val DOT = 6f

        /** What the dot and the temperature below it leave of [HEIGHT]. */
        const val MAX_DEPTH = 12

        /** Fewer degrees between the highest and the lowest temperature look as small as they are. */
        const val LEAST_RANGE = 5

        /** How many straight parts make up the smooth change from one color to the next. */
        const val BLEND_STEPS = 8

        fun Int.withoutAlpha(): Int = this and 0xFFFFFF
    }
}

/** On a dark and on a light widget. */
data class LineColor(
    val dark: Int,
    val light: Int,
) {
    constructor(dark: Long, light: Long) : this(dark.toInt(), light.toInt())

    /** This color for a [chance] of 0%, and [certain] for 100%. */
    fun towards(
        certain: LineColor,
        chance: Int,
    ) = LineColor(blend(chance / 100f, dark, certain.dark), blend(chance / 100f, light, certain.light))
}

/**
 * Of the line at an hour with this weather. What falls is the more intense, the higher its [chance]. One that isn't known
 * counts as certain, as in [Hour.isLikelyWet].
 */
fun Condition.lineColor(chance: Int?): LineColor =
    when (this) {
        Condition.CLEAR -> {
            LineColor(0xFFFFC83D, 0xFFC98A0A)
        }

        Condition.PARTLY_CLOUDY -> {
            LineColor(0xFFE3D6A2, 0xFF9A8248)
        }

        Condition.CLOUDY, Condition.FOG -> {
            LineColor(0xFFA3AFBC, 0xFF6F7B88)
        }

        Condition.POSSIBLE_RAIN, Condition.LIGHT_RAIN, Condition.RAIN -> {
            LineColor(0xFFD3E6FF, 0xFF8FBDEB).towards(LineColor(0xFF2F80FF, 0xFF0B4FC0), chance ?: 100)
        }

        Condition.POSSIBLE_SNOW, Condition.SNOW -> {
            LineColor(0xFFE6FBFF, 0xFF7FCFDD).towards(LineColor(0xFF22D3EE, 0xFF007F9E), chance ?: 100)
        }

        Condition.THUNDERSTORM -> {
            LineColor(0xFFE4D9FF, 0xFFBFA3EC).towards(LineColor(0xFF9B5CFF, 0xFF6A1FC2), chance ?: 100)
        }
    }

/** [share] of the way from the color [from] to the color [to], as light mixes, which keeps it bright on the way. */
private fun blend(
    share: Float,
    from: Int,
    to: Int,
): Int = ArgbEvaluator().evaluate(share, from, to) as Int
