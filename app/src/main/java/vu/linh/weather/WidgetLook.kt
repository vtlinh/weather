package vu.linh.weather

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.widget.RemoteViews

/** Whether the widget has light text on a dark background or the other way around. */
enum class WidgetTheme {
    DARK,
    LIGHT,

    /** As the phone's own theme, which can change during the day. */
    PHONE,
}

/** What the person can choose from, for a dark and a light widget. */
enum class BackgroundColor(
    val label: Int,
    val dark: Int,
    val light: Int,
) {
    PLAIN(R.string.color_plain, 0xFF000000.toInt(), 0xFFFFFFFF.toInt()),
    GRAY(R.string.color_gray, 0xFF2B2F36.toInt(), 0xFFE0E4E9.toInt()),
    BLUE(R.string.color_blue, 0xFF12305C.toInt(), 0xFFD3E4FB.toInt()),
    TEAL(R.string.color_teal, 0xFF0E3B3B.toInt(), 0xFFCFEDEA.toInt()),
    GREEN(R.string.color_green, 0xFF173D22.toInt(), 0xFFD6EFD9.toInt()),
    PURPLE(R.string.color_purple, 0xFF33205C.toInt(), 0xFFE5DAFA.toInt()),
    RED(R.string.color_red, 0xFF571C25.toInt(), 0xFFFBD9DC.toInt()),
    ORANGE(R.string.color_orange, 0xFF4E2E12.toInt(), 0xFFFCE4C8.toInt()),
}

/** How the person wants the widget to look. */
data class WidgetLook(
    val theme: WidgetTheme = WidgetTheme.DARK,
    val background: BackgroundColor = BackgroundColor.PLAIN,
    val isFrosted: Boolean = false,
) {
    fun isLight(context: Context): Boolean =
        theme == WidgetTheme.LIGHT ||
            (theme == WidgetTheme.PHONE && !context.resources.configuration.isNightModeActive)

    /** The widget's background, for a window over the home screen, with room to the edges of the screen. */
    fun windowBackground(context: Context): Drawable {
        val color = checkNotNull(context.getDrawable(R.drawable.widget_background)).mutate()
        color.setTint(if (isLight(context)) background.light else background.dark)
        val frosting = if (isFrosted) context.getDrawable(R.drawable.widget_frosting) else null
        val room = (16 * context.resources.displayMetrics.density).toInt()
        return InsetDrawable(LayerDrawable(listOfNotNull(color, frosting).toTypedArray()), room)
    }

    fun paintBackground(views: RemoteViews) {
        views.setThemedColor(R.id.background_color, "setColorFilter", background.dark, background.light)
        views.setViewVisibility(R.id.frosting, if (isFrosted) View.VISIBLE else View.GONE)
    }

    /** Colors the texts [ids] with the color [dark] on a dark background and [light] on a light one. */
    fun paintTexts(
        context: Context,
        views: RemoteViews,
        dark: Int,
        light: Int,
        vararg ids: Int,
    ) = ids.forEach { views.setThemedColor(it, "setTextColor", context.getColor(dark), context.getColor(light)) }

    /** As [paintTexts], for images of one color. */
    fun paintImages(
        context: Context,
        views: RemoteViews,
        dark: Int,
        light: Int,
        vararg ids: Int,
    ) = ids.forEach { views.setThemedColor(it, "setColorFilter", context.getColor(dark), context.getColor(light)) }

    /** Shows the [condition], at night with the [moon] of then. By day that is null. */
    fun setIcon(
        context: Context,
        views: RemoteViews,
        id: Int,
        condition: Condition,
        moon: Moon?,
    ) {
        val dark = condition.icon(context, moon, isOnLight = false)
        val light = condition.icon(context, moon, isOnLight = true)
        views.setIcon(id, "setImageIcon", byDay(dark, light), byNight(dark, light))
        views.setContentDescription(id, context.getText(condition.label))
    }

    private fun RemoteViews.setThemedColor(
        id: Int,
        method: String,
        dark: Int,
        light: Int,
    ) = setColorInt(id, method, byDay(dark, light), byNight(dark, light))

    /** The launcher shows the one while the phone's theme is light and the other while it is dark. */
    private fun <T> byDay(
        dark: T,
        light: T,
    ): T = if (theme == WidgetTheme.DARK) dark else light

    private fun <T> byNight(
        dark: T,
        light: T,
    ): T = if (theme == WidgetTheme.LIGHT) light else dark
}
