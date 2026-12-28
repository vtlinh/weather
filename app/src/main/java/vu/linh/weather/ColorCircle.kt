package vu.linh.weather

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity

/** A color to choose. The chosen one has a ring, with a gap between them, because the two can have the same color. */
fun colorCircle(
    context: Context,
    color: Int,
    isChosen: Boolean = false,
): Drawable {
    fun px(dp: Int) = (dp * context.resources.displayMetrics.density).toInt()

    fun oval(size: Int) =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(px(size), px(size))
        }
    val ring = oval(32)
    if (isChosen) ring.setStroke(px(2), context.getColor(R.color.accent))
    val circle = oval(24)
    circle.setColor(color)
    circle.setStroke(px(1), context.getColor(R.color.circle_edge))
    return LayerDrawable(arrayOf(ring, circle)).apply { setLayerGravity(1, Gravity.CENTER) }
}
