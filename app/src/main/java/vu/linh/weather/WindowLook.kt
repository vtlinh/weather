package vu.linh.weather

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ViewFlipper

/**
 * The widget's background, for a window over the home screen, with room to the edges of the screen. When the weather
 * is the background, it has the color of the sky of that [day]. It is solid also when the widget is see-through, because
 * the window's small texts would mix with the icons behind them.
 */
fun WidgetLook.windowBackground(
    context: Context,
    day: Day,
): Drawable {
    val shownSky = if (sky == SkyBackground.OFF) null else day.sky()
    val color = checkNotNull(context.getDrawable(R.drawable.widget_background)).mutate()
    color.setTint(
        if (isLight(context)) shownSky?.light ?: background.light else shownSky?.dark ?: background.dark,
    )
    val frosting = if (isFrosted) context.getDrawable(R.drawable.widget_frosting) else null
    val room = (16 * context.resources.displayMetrics.density).toInt()
    return InsetDrawable(LayerDrawable(listOfNotNull(color, frosting).toTypedArray()), room)
}

/** As [WidgetLook.setIcon], in the empty [frame] of the app's own window, where pictures need no shadow. */
fun WidgetLook.showIcon(
    frame: ViewGroup,
    condition: Condition,
    moon: Moon?,
    isOnLight: Boolean,
) {
    val context = frame.context
    frame.contentDescription = context.getText(condition.label)
    for (layer in icons.layersOf(context, condition, moon, movesIconsNow(context))) {
        val view = LayoutInflater.from(context).inflate(layer.movement ?: R.layout.icon_still, frame, false)
        view.findViewById<ImageView>(R.id.icon_part).setImageIcon(layer.picture(isOnLight))
        (view as? ViewFlipper)?.displayedChild = 0
        frame.addView(view)
    }
}
