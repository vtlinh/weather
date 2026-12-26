package vu.linh.weather

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.widget.RemoteViews
import java.time.Instant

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
    val sky: SkyBackground = SkyBackground.OFF,
) {
    fun isLight(context: Context): Boolean =
        theme == WidgetTheme.LIGHT ||
            (theme == WidgetTheme.PHONE && !context.resources.configuration.isNightModeActive)

    /**
     * The widget's background, for a window over the home screen, with room to the edges of the screen. When the weather
     * is the background, it has the color of the sky of that [day].
     */
    fun windowBackground(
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

    /** With the weather [now] when the person wants that and there is any, else with the color they chose. */
    fun paintBackground(
        context: Context,
        views: RemoteViews,
        weather: Weather?,
        now: Instant,
    ) {
        val shownSky = if (sky == SkyBackground.OFF) null else weather?.sky(now)
        tint(views, R.id.background_color, shownSky?.dark ?: background.dark, shownSky?.light ?: background.light)
        views.setViewVisibility(R.id.sky, if (shownSky == null) View.GONE else View.VISIBLE)
        views.removeAllViews(R.id.sky)
        shownSky?.paint(context, views, R.id.sky, this)
        views.setViewVisibility(R.id.frosting, if (isFrosted) View.VISIBLE else View.GONE)
    }

    /** Gives the picture [id] the color [dark] on a dark widget and [light] on a light one. */
    fun tint(
        views: RemoteViews,
        id: Int,
        dark: Int,
        light: Int,
    ) = views.setThemedColor(id, "setColorFilter", dark, light)

    /** As [tint], for a progress bar that goes on without end. */
    fun tintMoving(
        views: RemoteViews,
        id: Int,
        dark: Int,
        light: Int,
    ) {
        val onDark = ColorStateList.valueOf(dark)
        val onLight = ColorStateList.valueOf(light)
        views.setColorStateList(id, "setIndeterminateTintList", byDay(onDark, onLight), byNight(onDark, onLight))
    }

    /** Colors the texts [ids] with the color [dark] on a dark background and [light] on a light one. */
    fun paintTexts(
        context: Context,
        views: RemoteViews,
        dark: Int,
        light: Int,
        vararg ids: Int,
    ) = ids.forEach {
        views.setThemedColor(it, "setTextColor", context.getColor(darkTextColor(dark)), context.getColor(light))
    }

    /** As [paintTexts], for images of one color. */
    fun paintImages(
        context: Context,
        views: RemoteViews,
        dark: Int,
        light: Int,
        vararg ids: Int,
    ) = ids.forEach { tint(views, it, context.getColor(darkTextColor(dark)), context.getColor(light)) }

    /** A sky by day is brighter than any color for a dark widget, so what is grayish on those is nearly white on it. */
    private fun darkTextColor(color: Int): Int =
        when {
            sky == SkyBackground.OFF -> color
            color == R.color.widget_day -> R.color.widget_day_on_sky
            color == R.color.widget_chance -> R.color.widget_chance_on_sky
            color == R.color.widget_warning -> R.color.widget_warning_on_sky
            else -> color
        }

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
