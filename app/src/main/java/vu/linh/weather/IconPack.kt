package vu.linh.weather

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.graphics.drawable.LayerDrawable

/**
 * What weather icons are made of. In the order of the arrays in icon_packs.xml, which art/icons.mjs writes. An app can't
 * move anything in a widget, but the launcher moves what is in the layout [moving].
 */
enum class IconPart(
    val moving: Int? = null,
) {
    SUN_RAYS(R.layout.icon_turning),
    SUN,

    // Behind a cloud.
    SMALL_RAYS(R.layout.icon_turning_small),
    SMALL_SUN,
    CLOUD(R.layout.icon_drifting),
    BACK_CLOUD(R.layout.icon_drifting_back),
    FRONT_CLOUD(R.layout.icon_drifting),

    // With room for what falls out of it.
    HIGH_CLOUD,
    FOG(R.layout.icon_drifting),
    MORE_FOG(R.layout.icon_drifting_back),
    LIGHT_RAIN(R.layout.icon_falling),
    RAIN(R.layout.icon_falling),
    MORE_RAIN(R.layout.icon_falling_later),
    SNOW(R.layout.icon_snowing),
    MORE_SNOW(R.layout.icon_snowing_later),
    STORM_RAIN(R.layout.icon_falling),
    BOLT(R.layout.icon_flashing),
    POSSIBLE_RAYS(R.layout.icon_turning_small),
    POSSIBLE_SUN,
    POSSIBLE_CLOUD,
    POSSIBLE_RAIN(R.layout.icon_falling),
    POSSIBLE_SNOW(R.layout.icon_snowing),
    POSSIBLE_MORE_SNOW(R.layout.icon_snowing_later),

    /** The full one, of which [Moon] shows as much as is lit. */
    MOON(R.layout.icon_glowing),
}

/** How the rays of a pack's suns move. */
enum class Rays {
    TURN,

    /** Behind a cloud they fade instead, because they end where the cloud begins. */
    TURN_ALONE,
    FADE,
}

/** A look for the weather icons that the person can choose, still or moving. */
enum class IconPack(
    val label: Int,
    private val onDark: Int,
    private val onLight: Int,
    private val rays: Rays,
    /** For the packs that draw the moon as a line. They have no picture of it. */
    val moonLine: MoonLine? = null,
    /** Whether its pictures get the color of the widget's texts. */
    private val isOneColor: Boolean = false,
    val isPixelated: Boolean = false,
) {
    CLASSIC(R.string.icons_classic, R.array.icons_classic, R.array.icons_classic_on_light, Rays.TURN),
    SIMPLE(R.string.icons_simple, R.array.icons_simple, R.array.icons_simple_on_light, Rays.FADE),
    LINES(
        R.string.icons_lines,
        R.array.icons_lines,
        R.array.icons_lines_on_light,
        Rays.TURN_ALONE,
        MoonLine(2.3f, 0xFFFFE08A.toInt(), 0xFFB98A1C.toInt()),
    ),
    FINE(
        R.string.icons_fine,
        R.array.icons_fine,
        R.array.icons_fine,
        Rays.TURN_ALONE,
        MoonLine(1.6f, 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt()),
        isOneColor = true,
    ),
    SOLID(R.string.icons_solid, R.array.icons_solid, R.array.icons_solid, Rays.TURN_ALONE, isOneColor = true),
    PAPER(R.string.icons_paper, R.array.icons_paper, R.array.icons_paper_on_light, Rays.TURN),
    WATERCOLOR(R.string.icons_watercolor, R.array.icons_watercolor, R.array.icons_watercolor_on_light, Rays.TURN),
    PIXELS(R.string.icons_pixels, R.array.icons_pixels, R.array.icons_pixels_on_light, Rays.FADE, isPixelated = true),
    NEON(
        R.string.icons_neon,
        R.array.icons_neon,
        R.array.icons_neon_on_light,
        Rays.TURN_ALONE,
        MoonLine(1.9f, 0xFFFFE27A.toInt(), 0xFFC98A00.toInt(), glows = true),
    ),
    GLASS(R.string.icons_glass, R.array.icons_glass, R.array.icons_glass_on_light, Rays.FADE),
    ROUND(R.string.icons_round, R.array.icons_round, R.array.icons_round_on_light, Rays.TURN),
    ;

    /** Whether what is behind a cloud ends at it, with a gap, instead of the cloud covering it. */
    val cutsWhatIsBehind = rays == Rays.TURN_ALONE

    /** Null when this pack has nothing for that [part]. */
    fun picture(
        context: Context,
        part: IconPart,
        isOnLight: Boolean,
    ): Icon? {
        val pictures = context.resources.obtainTypedArray(if (isOnLight) onLight else onDark)
        val picture = pictures.getResourceId(part.ordinal, 0)
        pictures.recycle()
        return if (picture == 0) null else tint(context, Icon.createWithResource(context, picture), isOnLight)
    }

    /** Gives the [picture] this pack's color, if it has only one. */
    fun tint(
        context: Context,
        picture: Icon,
        isOnLight: Boolean,
    ): Icon {
        if (!isOneColor) return picture
        return picture.setTint(context.getColor(if (isOnLight) R.color.widget_text_light else R.color.widget_text))
    }

    /** The layout that moves this [part], or null when it stands still. */
    fun movementOf(part: IconPart): Int? {
        val isBehind = part == IconPart.SMALL_RAYS || part == IconPart.POSSIBLE_RAYS
        val fades =
            when (rays) {
                Rays.TURN -> false
                Rays.TURN_ALONE -> isBehind
                Rays.FADE -> isBehind || part == IconPart.SUN_RAYS
            }
        return if (fades) R.layout.icon_fading else part.moving
    }

    /**
     * The parts of the icon for [condition] from back to front, at night with the [moon] of then. By day that is null.
     * Each comes with its picture on a dark or a light background.
     */
    fun partsOf(
        context: Context,
        condition: Condition,
        moon: Moon?,
    ): List<Pair<IconPart, (isOnLight: Boolean) -> Icon>> {
        val parts = condition.parts(isNight = moon != null)
        return parts
            .filter { it == IconPart.MOON || picture(context, it, isOnLight = false) != null }
            .map { part ->
                part to { isOnLight ->
                    if (part == IconPart.MOON) {
                        tint(context, checkNotNull(moon).picture(context, this, parts, isOnLight), isOnLight)
                    } else {
                        checkNotNull(picture(context, part, isOnLight))
                    }
                }
            }
    }

    /** The whole icon, as [partsOf] describes it. */
    fun icon(
        context: Context,
        condition: Condition,
        moon: Moon?,
        isOnLight: Boolean,
    ): Drawable {
        val pictures =
            partsOf(context, condition, moon).map { (_, picture) ->
                picture(isOnLight).loadDrawable(context)
            }
        return LayerDrawable(pictures.toTypedArray())
    }
}

/** From back to front. In those with no sun or moon, day and night look the same. */
private fun Condition.parts(isNight: Boolean): List<IconPart> =
    when (this) {
        Condition.CLEAR -> {
            if (isNight) listOf(IconPart.MOON) else listOf(IconPart.SUN_RAYS, IconPart.SUN)
        }

        Condition.PARTLY_CLOUDY -> {
            val behind = if (isNight) listOf(IconPart.MOON) else listOf(IconPart.SMALL_RAYS, IconPart.SMALL_SUN)
            behind + IconPart.CLOUD
        }

        Condition.CLOUDY -> {
            listOf(IconPart.BACK_CLOUD, IconPart.FRONT_CLOUD)
        }

        Condition.FOG -> {
            listOf(IconPart.HIGH_CLOUD, IconPart.FOG, IconPart.MORE_FOG)
        }

        Condition.POSSIBLE_RAIN, Condition.POSSIBLE_SNOW -> {
            val behind = if (isNight) listOf(IconPart.MOON) else listOf(IconPart.POSSIBLE_RAYS, IconPart.POSSIBLE_SUN)
            val falling =
                if (this == Condition.POSSIBLE_RAIN) {
                    listOf(IconPart.POSSIBLE_RAIN)
                } else {
                    listOf(IconPart.POSSIBLE_SNOW, IconPart.POSSIBLE_MORE_SNOW)
                }
            behind + falling + IconPart.POSSIBLE_CLOUD
        }

        Condition.LIGHT_RAIN -> {
            listOf(IconPart.LIGHT_RAIN, IconPart.HIGH_CLOUD)
        }

        Condition.RAIN -> {
            listOf(IconPart.RAIN, IconPart.MORE_RAIN, IconPart.HIGH_CLOUD)
        }

        Condition.SNOW -> {
            listOf(IconPart.SNOW, IconPart.MORE_SNOW, IconPart.HIGH_CLOUD)
        }

        Condition.THUNDERSTORM -> {
            listOf(IconPart.STORM_RAIN, IconPart.HIGH_CLOUD, IconPart.BOLT)
        }
    }
