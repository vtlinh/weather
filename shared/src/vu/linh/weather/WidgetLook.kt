package vu.linh.weather

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Icon
import android.widget.RemoteViews
import java.time.Instant

/** Whether the widget has light text on a dark background or the other way around. */
enum class WidgetTheme {
    DARK,
    LIGHT,

    /** As the phone's own theme, which can change during the day. */
    PHONE,
}

/** Whether the phone, or a window with a theme of its own, is light now. */
val Context.hasLightTheme: Boolean
    get() = !resources.configuration.isNightModeActive

/** A color on a dark widget, and what it is on a light one. */
data class ThemedColor(
    val dark: Int,
    val light: Int,
) {
    constructor(dark: Long, light: Long) : this(dark.toInt(), light.toInt())

    fun on(isLight: Boolean): Int = if (isLight) light else dark
}

/** The colors of the widget's texts and signs, on a plain dark background, on a brighter one, and on a light one. */
enum class Ink(
    private val dark: Int,
    private val onSky: Int,
    private val light: Int,
) {
    STRONG(R.color.widget_text, R.color.widget_text, R.color.widget_text_light),
    SOFT(R.color.widget_day, R.color.widget_day_on_sky, R.color.widget_day_light),
    CHANCE(R.color.widget_chance, R.color.widget_chance_on_sky, R.color.widget_chance_light),
    WARNING(R.color.widget_warning, R.color.widget_warning_on_sky, R.color.widget_warning_light),
    ;

    fun color(
        context: Context,
        isOnSky: Boolean = false,
    ) = ThemedColor(context.getColor(if (isOnSky) onSky else dark), context.getColor(light))
}

/** What the person can choose from. */
enum class BackgroundColor(
    val label: Int,
    dark: Long,
    light: Long,
) {
    PLAIN(R.string.color_plain, 0xFF000000, 0xFFFFFFFF),
    GRAY(R.string.color_gray, 0xFF2B2F36, 0xFFE0E4E9),
    BLUE(R.string.color_blue, 0xFF12305C, 0xFFD3E4FB),
    TEAL(R.string.color_teal, 0xFF0E3B3B, 0xFFCFEDEA),
    GREEN(R.string.color_green, 0xFF173D22, 0xFFD6EFD9),
    PURPLE(R.string.color_purple, 0xFF33205C, 0xFFE5DAFA),
    RED(R.string.color_red, 0xFF571C25, 0xFFFBD9DC),
    ORANGE(R.string.color_orange, 0xFF4E2E12, 0xFFFCE4C8),
    ;

    val color = ThemedColor(dark, light)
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
            (theme == WidgetTheme.PHONE && context.hasLightTheme)

    /** With the weather [now] when the person wants that and there is any, else with the color they chose. */
    fun paintBackground(
        context: Context,
        views: RemoteViews,
        weather: Weather?,
        now: Instant,
    ) {
        // Without it when nobody would see it, because the launcher uses the battery for a sky that moves.
        val shownSky = if (sky == SkyBackground.OFF || transparency == 100) null else weather?.sky(now)
        tint(views, R.id.background_color, shownSky?.color ?: background.color)
        views.setVisible(shownSky != null, R.id.sky)
        views.removeAllViews(R.id.sky)
        shownSky?.paint(context, views, R.id.sky, this)
        views.setVisible(isFrosted, R.id.frosting)
        views.setFloat(R.id.background_layers, "setAlpha", 1 - transparency / 100f)
    }

    /** Every text of the widget is set with this, which gives it a shadow when it needs one. */
    fun setText(
        context: Context,
        views: RemoteViews,
        id: Int,
        text: CharSequence,
    ) = views.setTextViewText(id, shadowed(context, text))

    /** This [text], with a shadow when it needs one. */
    fun shadowed(
        context: Context,
        text: CharSequence,
    ): CharSequence {
        if (!isSeeThrough) return text
        // Unlike a color, the shadow can't switch with the phone's theme until the widget is drawn again.
        return text.withShadow(context, if (isLight(context)) R.style.ShadowOnLight else R.style.ShadowOnDark)
    }

    /** Gives the picture [id] this [color]. */
    fun tint(
        views: RemoteViews,
        id: Int,
        color: ThemedColor,
    ) = views.setThemedColor(id, "setColorFilter", color)

    /** As [tint], for a progress bar that goes on without end. */
    fun tintMoving(
        views: RemoteViews,
        id: Int,
        color: ThemedColor,
    ) {
        val onDark = ColorStateList.valueOf(color.dark)
        val onLight = ColorStateList.valueOf(color.light)
        views.setColorStateList(id, "setIndeterminateTintList", byDay(onDark, onLight), byNight(onDark, onLight))
    }

    fun paintTexts(
        context: Context,
        views: RemoteViews,
        ink: Ink,
        vararg ids: Int,
    ) = ids.forEach { views.setThemedColor(it, "setTextColor", colorOf(context, ink)) }

    /** Shows the [picture], which has only one color, in the view [id]. */
    fun paintImage(
        context: Context,
        views: RemoteViews,
        id: Int,
        picture: Int,
        ink: Ink,
    ) {
        val color = colorOf(context, ink)
        setPicture(context, views, id) { Icon.createWithResource(context, picture).setTint(color.on(it)) }
    }

    /** A sky by day or a wallpaper is brighter than any color for a dark widget, so what is grayish on those is nearly white. */
    private fun colorOf(
        context: Context,
        ink: Ink,
    ) = ink.color(context, isOnSky = sky != SkyBackground.OFF || isSeeThrough)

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

    fun movesIconsNow(context: Context) = movesIcons && mayMove(context)

    /** Shows what [picture] is on a dark or on a light widget. One that [isSmall] needs fewer pixels. */
    fun setPicture(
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
        color: ThemedColor,
    ) = setColorInt(id, method, byDay(color.dark, color.light), byNight(color.dark, color.light))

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
