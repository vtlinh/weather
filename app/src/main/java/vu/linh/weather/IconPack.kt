package vu.linh.weather

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.graphics.drawable.LayerDrawable

/** What weather icons are made of. In the order of the arrays in icon_packs.xml, which art/icons.mjs writes. */
enum class IconPart {
    SUN_RAYS,
    SUN,

    // Behind a cloud.
    SMALL_RAYS,
    SMALL_SUN,
    CLOUD,
    BACK_CLOUD,
    FRONT_CLOUD,

    // With room for what falls out of it.
    HIGH_CLOUD,
    FOG,
    MORE_FOG,
    LIGHT_RAIN,
    RAIN,
    MORE_RAIN,
    SNOW,
    MORE_SNOW,
    STORM_RAIN,
    BOLT,
    POSSIBLE_RAYS,
    POSSIBLE_SUN,
    POSSIBLE_CLOUD,
    POSSIBLE_RAIN,
    POSSIBLE_SNOW,
    POSSIBLE_MORE_SNOW,

    /** The full one, of which [Moon] shows as much as is lit. */
    MOON,
}

/** How the rays of a pack's suns move. */
enum class Rays {
    TURN,

    /** Behind a cloud they fade instead, because they end where the cloud begins. */
    TURN_ALONE,

    /** They grow and shrink, like the halo that some packs have instead of rays. */
    BEAM,
}

/**
 * A picture that is a part of an icon. An app can't move anything in a widget, but the launcher moves what is in the layout
 * [movement]. Without one it stands still.
 */
class IconLayer(
    val movement: Int?,
    val picture: (isOnLight: Boolean) -> Icon,
)

/** The [layers] from back to front as one picture, which stands still. */
fun iconOf(
    context: Context,
    layers: List<IconLayer>,
    isOnLight: Boolean,
): Drawable = LayerDrawable(layers.map { it.picture(isOnLight).loadDrawable(context) }.toTypedArray())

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
    SIMPLE(R.string.icons_simple, R.array.icons_simple, R.array.icons_simple_on_light, Rays.BEAM),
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
    PIXELS(R.string.icons_pixels, R.array.icons_pixels, R.array.icons_pixels_on_light, Rays.BEAM, isPixelated = true),
    NEON(
        R.string.icons_neon,
        R.array.icons_neon,
        R.array.icons_neon_on_light,
        Rays.TURN_ALONE,
        MoonLine(1.9f, 0xFFFFE27A.toInt(), 0xFFC98A00.toInt(), glows = true),
    ),
    GLASS(R.string.icons_glass, R.array.icons_glass, R.array.icons_glass_on_light, Rays.BEAM),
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
    private fun tint(
        context: Context,
        picture: Icon,
        isOnLight: Boolean,
    ): Icon {
        if (!isOneColor) return picture
        return picture.setTint(context.getColor(if (isOnLight) R.color.widget_text_light else R.color.widget_text))
    }

    /** The layout that moves this [part] of an icon made of [parts], or null when it stands still. */
    private fun movementOf(
        part: IconPart,
        parts: List<IconPart>,
    ): Int? =
        when (part) {
            IconPart.SUN_RAYS -> {
                if (rays == Rays.BEAM) R.layout.icon_beaming else R.layout.icon_turning
            }

            IconPart.SUN -> {
                R.layout.icon_pulsing
            }

            IconPart.SMALL_RAYS, IconPart.POSSIBLE_RAYS -> {
                when (rays) {
                    Rays.TURN -> R.layout.icon_turning_small
                    Rays.TURN_ALONE -> R.layout.icon_fading
                    Rays.BEAM -> R.layout.icon_beaming_small
                }
            }

            // What ends at the cloud before it moves with that cloud.
            IconPart.SMALL_SUN, IconPart.POSSIBLE_SUN -> {
                if (cutsWhatIsBehind) R.layout.icon_drifting else null
            }

            IconPart.BACK_CLOUD -> {
                if (cutsWhatIsBehind) R.layout.icon_drifting else R.layout.icon_drifting_back
            }

            IconPart.MOON -> {
                when {
                    parts.size == 1 -> R.layout.icon_glowing
                    cutsWhatIsBehind -> R.layout.icon_drifting
                    else -> R.layout.icon_drifting_back
                }
            }

            IconPart.CLOUD, IconPart.FRONT_CLOUD, IconPart.HIGH_CLOUD, IconPart.POSSIBLE_CLOUD, IconPart.FOG -> {
                R.layout.icon_drifting
            }

            IconPart.MORE_FOG -> {
                R.layout.icon_drifting_back
            }

            IconPart.LIGHT_RAIN, IconPart.RAIN, IconPart.STORM_RAIN, IconPart.POSSIBLE_RAIN -> {
                R.layout.icon_falling
            }

            IconPart.MORE_RAIN -> {
                R.layout.icon_falling_later
            }

            IconPart.SNOW, IconPart.POSSIBLE_SNOW -> {
                R.layout.icon_snowing
            }

            IconPart.MORE_SNOW, IconPart.POSSIBLE_MORE_SNOW -> {
                R.layout.icon_snowing_later
            }

            IconPart.BOLT -> {
                R.layout.icon_flashing
            }
        }

    /** The icon for [condition] from back to front, at night with the [moon] of then. By day that is null. */
    fun layersOf(
        context: Context,
        condition: Condition,
        moon: Moon?,
    ): List<IconLayer> {
        val parts = condition.parts(isNight = moon != null)
        return parts
            .filter { it == IconPart.MOON || picture(context, it, isOnLight = false) != null }
            .map { part ->
                IconLayer(movementOf(part, parts)) { isOnLight ->
                    if (part == IconPart.MOON) {
                        tint(context, checkNotNull(moon).picture(context, this, parts, isOnLight), isOnLight)
                    } else {
                        checkNotNull(picture(context, part, isOnLight))
                    }
                }
            }
    }

    /** The icon for the sun that rises or sets, which goes with every pack. */
    fun layersOfSun(
        context: Context,
        isRising: Boolean,
    ): List<IconLayer> {
        fun layer(
            movement: Int?,
            picture: Int,
        ) = IconLayer(movement) { tint(context, Icon.createWithResource(context, picture), isOnLight = it) }
        return if (isRising) {
            listOf(layer(R.layout.icon_rising, R.drawable.sunrise_sun), layer(null, R.drawable.sunrise_horizon))
        } else {
            listOf(layer(R.layout.icon_setting, R.drawable.sunset_sun), layer(null, R.drawable.sunset_horizon))
        }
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
