package vu.linh.weather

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
 * The line through the temperatures of the hours, as [degrees] has them for each column. It is null where the sun rises
 * or sets, which the line passes by.
 *
 * The app doesn't know the widget's size, so the launcher stretches a picture of the line to fit, while the dots on it are
 * views of their own that stay round. Both share out the height as widget_hour.xml does.
 */
class TemperatureCurve(
    private val degrees: List<Int?>,
) {
    private val high = degrees.filterNotNull().maxOrNull() ?: 0
    private val low = degrees.filterNotNull().minOrNull() ?: 0

    /** How far below the highest place on the curve a [temperature] of it is, up to [MAX_DEPTH]. */
    fun depthOf(temperature: Int): Int {
        val belowMiddle = (high + low) / 2.0 - temperature
        return ((0.5 + belowMiddle / maxOf(high - low, LEAST_RANGE)) * MAX_DEPTH).roundToInt()
    }

    /** Null without a temperature. It is [width] dp wide, for columns of [columnWeight] with [gaps] of 1 between them. */
    fun draw(
        context: Context,
        width: Float,
        columnWeight: Int,
        gaps: Int,
    ): Bitmap? {
        val dots = degrees.withIndex().mapNotNull { (column, temperature) -> temperature?.let { column to it } }
        if (dots.isEmpty()) return null
        val density = context.resources.displayMetrics.density
        val bitmap =
            Bitmap.createBitmap((width * density).toInt(), (HEIGHT * density).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(density, density)

        val allWeights = degrees.size * columnWeight + (degrees.size - 1) * gaps

        fun middleOf(column: Int) = width * (column * (columnWeight + gaps) + columnWeight / 2f) / allWeights

        val points = dots.map { (column, temperature) -> PointF(middleOf(column), depthOf(temperature) + DOT / 2) }
        val path = Path()
        path.moveTo(0f, points.first().y)
        path.lineTo(points.first().x, points.first().y)
        points.zipWithNext { from, to ->
            // Level at every dot, so that the line never goes above or below them.
            val between = (from.x + to.x) / 2
            path.cubicTo(between, from.y, between, to.y, to.x, to.y)
        }
        path.lineTo(width, points.last().y)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = LINE
        // The widget colors it. It fades out at both ends.
        val fade = middleOf(0) / width
        paint.shader =
            LinearGradient(
                0f,
                0f,
                width,
                0f,
                intArrayOf(Color.TRANSPARENT, Color.WHITE, Color.WHITE, Color.TRANSPARENT),
                floatArrayOf(0f, fade, 1 - fade, 1f),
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

        /** In dp. */
        const val LINE = 1.5f
    }
}
