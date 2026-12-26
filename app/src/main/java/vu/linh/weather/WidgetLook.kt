package vu.linh.weather

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.ViewFlipper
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
    /** In percent. At 100, nothing of the background is left. */
    val transparency: Int = 0,
    val icons: IconPack = IconPack.CLASSIC,
    val movesIcons: Boolean = false,
) {
    /** Texts and icons then have a shadow, because the wallpaper behind them can have any color. */
    private val isSeeThrough = transparency > 0

    fun isLight(context: Context): Boolean =
        theme == WidgetTheme.LIGHT ||
            (theme == WidgetTheme.PHONE && !context.resources.configuration.isNightModeActive)

    /**
     * The widget's background, for a window over the home screen, with room to the edges of the screen. When the weather
     * is the background, it has the color of the sky of that [day]. It is solid also when the widget is see-through, because
     * the window's small texts would mix with the icons behind them.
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
        // Without it when nobody would see it, because the launcher uses the battery for a sky that moves.
        val shownSky = if (sky == SkyBackground.OFF || transparency == 100) null else weather?.sky(now)
        tint(views, R.id.background_color, shownSky?.dark ?: background.dark, shownSky?.light ?: background.light)
        views.setViewVisibility(R.id.sky, if (shownSky == null) View.GONE else View.VISIBLE)
        views.removeAllViews(R.id.sky)
        shownSky?.paint(context, views, R.id.sky, this)
        views.setViewVisibility(R.id.frosting, if (isFrosted) View.VISIBLE else View.GONE)
        views.setFloat(R.id.background_layers, "setAlpha", 1 - transparency / 100f)
    }

    /** Every text of the widget is set with this, which gives it a shadow when it needs one. */
    fun setText(
        context: Context,
        views: RemoteViews,
        id: Int,
        text: CharSequence,
    ) {
        // Unlike a color, the shadow can't switch with the phone's theme until the widget is drawn again.
        val style = if (isLight(context)) R.style.ShadowOnLight else R.style.ShadowOnDark
        views.setTextViewText(id, if (isSeeThrough) text.withShadow(context, style) else text)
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

    /** As [paintTexts], for a [picture] of one color in the view [id]. */
    fun paintImage(
        context: Context,
        views: RemoteViews,
        id: Int,
        picture: () -> Icon,
        dark: Int,
        light: Int,
    ) {
        setPicture(context, views, id) { picture().setTint(context.getColor(if (it) light else darkTextColor(dark))) }
    }

    /** A sky by day or a wallpaper is brighter than any color for a dark widget, so what is grayish on those is nearly white. */
    private fun darkTextColor(color: Int): Int =
        when {
            sky == SkyBackground.OFF && !isSeeThrough -> color
            color == R.color.widget_day -> R.color.widget_day_on_sky
            color == R.color.widget_chance -> R.color.widget_chance_on_sky
            color == R.color.widget_warning -> R.color.widget_warning_on_sky
            else -> color
        }

    /** Shows the [condition] in the empty view [id], at night with the [moon] of then. By day that is null. */
    fun setIcon(
        context: Context,
        views: RemoteViews,
        id: Int,
        condition: Condition,
        moon: Moon?,
    ) {
        views.setContentDescription(id, context.getText(condition.label))
        setLayers(context, views, id, icons.layersOf(context, condition, moon, movesIconsNow(context)))
    }

    /** Shows a sunrise or a sunset in the empty view [id]. */
    fun setSunIcon(
        context: Context,
        views: RemoteViews,
        id: Int,
        isRising: Boolean,
    ) = setLayers(context, views, id, icons.layersOfSun(context, isRising, movesIconsNow(context)))

    private fun setLayers(
        context: Context,
        views: RemoteViews,
        id: Int,
        layers: List<IconLayer>,
    ) {
        views.removeAllViews(id)
        // One shadow around the whole icon, and one picture to send to the launcher instead of one for each part.
        val shown =
            if (isSeeThrough && layers.all { it.movement == null }) {
                listOf(IconLayer(movement = null) { iconOf(context, layers, isOnLight = it).toIcon() })
            } else {
                layers
            }
        for ((index, layer) in shown.withIndex()) {
            val view = RemoteViews(context.packageName, layer.movement ?: R.layout.icon_still)
            setPicture(context, view, R.id.icon_part, layer.isSmall, layer.picture)
            // Begins at once, and not only after the first pause between two rounds.
            if (layer.movement != null) view.setDisplayedChild(R.id.icon_movement, 0)
            views.addStableView(id, view, index)
        }
    }

    /** As [setIcon], in the empty [frame] of the app's own window, where pictures need no shadow. */
    fun showIcon(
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

    private fun movesIconsNow(context: Context) = movesIcons && mayMove(context)

    /** Shows what [picture] is on a dark or on a light widget. One that [isSmall] needs fewer pixels. */
    private fun setPicture(
        context: Context,
        views: RemoteViews,
        id: Int,
        isSmall: Boolean = false,
        picture: (isOnLight: Boolean) -> Icon,
    ) {
        fun icon(isOnLight: Boolean): Icon {
            if (!isSeeThrough) return picture(isOnLight)
            val color = if (isOnLight) R.color.shadow_on_light else R.color.shadow_on_dark
            return picture(isOnLight).withShadow(context, color, every = if (isSmall) 2 else 1)
        }
        // Both only when needed, because pictures with a shadow are large.
        when (theme) {
            WidgetTheme.DARK -> views.setImageViewIcon(id, icon(isOnLight = false))
            WidgetTheme.LIGHT -> views.setImageViewIcon(id, icon(isOnLight = true))
            WidgetTheme.PHONE -> views.setIcon(id, "setImageIcon", icon(isOnLight = true), icon(isOnLight = false))
        }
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
