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
    SNOW,
    STORM_RAIN,
    BOLT,
    POSSIBLE_RAYS,
    POSSIBLE_SUN,
    POSSIBLE_CLOUD,
    POSSIBLE_RAIN,
    POSSIBLE_SNOW,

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

/** How drops fall one after the other. With fewer of them, there is more time between two. */
private val FALLING =
    listOf(
        R.layout.icon_falling_1,
        R.layout.icon_falling_2,
        R.layout.icon_falling_3,
        R.layout.icon_falling_4,
        R.layout.icon_falling_5,
    )
private val SNOWING =
    listOf(
        R.layout.icon_snowing_1,
        R.layout.icon_snowing_2,
        R.layout.icon_snowing_3,
        R.layout.icon_snowing_4,
        R.layout.icon_snowing_5,
    )

/** One for each picture of a bolt, which show more and more of it. */
private val STRIKING =
    listOf(
        R.layout.icon_striking_1,
        R.layout.icon_striking_2,
        R.layout.icon_striking_3,
        R.layout.icon_striking_4,
    )

/**
 * A picture that is a part of an icon. An app can't move anything in a widget, but the launcher moves what is in the layout
 * [movement]. Without one it stands still.
 */
class IconLayer(
    val movement: Int?,
    /** A drop, or a bolt that isn't whole yet: too small or too short to see that its picture has fewer pixels. */
    val isSmall: Boolean = false,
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

    /**
     * None when this pack has nothing for that [part]. Several when it is drops or flakes, or a bolt on its way down, whose
     * last one is the whole bolt.
     */
    fun pictures(
        context: Context,
        part: IconPart,
        isOnLight: Boolean,
    ): List<Icon> {
        fun idsIn(array: Int): List<Int> {
            val items = context.resources.obtainTypedArray(array)
            return List(items.length()) { items.getResourceId(it, 0) }.also { items.recycle() }
        }
        val id = idsIn(if (isOnLight) onLight else onDark)[part.ordinal]
        val pictures =
            when {
                id == 0 -> emptyList()
                context.resources.getResourceTypeName(id) == "array" -> idsIn(id)
                else -> listOf(id)
            }
        return pictures.map { tint(context, Icon.createWithResource(context, it), isOnLight) }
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

    /** The layout that moves the picture [index] of the [count] of this [part] of an icon made of [parts], if one does. */
    private fun movementOf(
        part: IconPart,
        parts: List<IconPart>,
        index: Int,
        count: Int,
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
                FALLING[index * FALLING.size / count]
            }

            IconPart.SNOW, IconPart.POSSIBLE_SNOW -> {
                SNOWING[index * SNOWING.size / count]
            }

            IconPart.BOLT -> {
                STRIKING[index]
            }
        }

    /**
     * The icon for [condition] from back to front, at night with the [moon] of then. By day that is null. When it doesn't
     * move, it lacks what shows only on the way.
     */
    fun layersOf(
        context: Context,
        condition: Condition,
        moon: Moon?,
        isMoving: Boolean = false,
    ): List<IconLayer> {
        val parts = condition.parts(isNight = moon != null)
        return parts.flatMap { part ->
            if (part == IconPart.MOON) {
                val movement = if (isMoving) movementOf(part, parts, index = 0, count = 1) else null
                val layer =
                    IconLayer(movement) { isOnLight ->
                        tint(context, checkNotNull(moon).picture(context, this, parts, isOnLight), isOnLight)
                    }
                return@flatMap listOf(layer)
            }
            val dark = pictures(context, part, isOnLight = false)
            val light = pictures(context, part, isOnLight = true)
            val layers =
                dark.indices.map { index ->
                    val movement = if (isMoving) movementOf(part, parts, index, dark.size) else null
                    val isWholeBolt = part == IconPart.BOLT && index == dark.lastIndex
                    IconLayer(
                        movement,
                        isSmall = dark.size > 1 && !isWholeBolt,
                    ) { if (it) light[index] else dark[index] }
                }
            if (part == IconPart.BOLT && !isMoving) layers.takeLast(1) else layers
        }
    }

    /** The icon for the sun that rises or sets, which goes with every pack. */
    fun layersOfSun(
        context: Context,
        isRising: Boolean,
        isMoving: Boolean,
    ): List<IconLayer> {
        fun layer(
            picture: Int,
            movement: Int? = null,
        ) = IconLayer(movement) { tint(context, Icon.createWithResource(context, picture), isOnLight = it) }
        val sun =
            when {
                isMoving && isRising -> layer(R.drawable.sunrise_disc, R.layout.icon_rising)
                isMoving -> layer(R.drawable.sunset_disc, R.layout.icon_setting)
                isRising -> layer(R.drawable.sunrise_sun)
                else -> layer(R.drawable.sunset_sun)
            }
        return listOf(sun, layer(if (isRising) R.drawable.sunrise_horizon else R.drawable.sunset_horizon))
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
                    IconPart.POSSIBLE_RAIN
                } else {
                    IconPart.POSSIBLE_SNOW
                }
            behind + falling + IconPart.POSSIBLE_CLOUD
        }

        Condition.LIGHT_RAIN -> {
            listOf(IconPart.LIGHT_RAIN, IconPart.HIGH_CLOUD)
        }

        Condition.RAIN -> {
            listOf(IconPart.RAIN, IconPart.HIGH_CLOUD)
        }

        Condition.SNOW -> {
            listOf(IconPart.SNOW, IconPart.HIGH_CLOUD)
        }

        Condition.THUNDERSTORM -> {
            listOf(IconPart.STORM_RAIN, IconPart.HIGH_CLOUD, IconPart.BOLT)
        }
    }
