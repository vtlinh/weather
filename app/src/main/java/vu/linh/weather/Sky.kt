package vu.linh.weather

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import android.widget.RemoteViews
import java.time.Instant

/** Whether the widget's background is the weather there is now, instead of a color. In the order of R.array.sky_choices. */
enum class SkyBackground {
    OFF,
    STILL,
    MOVING,
}

/**
 * What can be in the sky, from back to front, tinted [dark] or [light] as the widget's theme is. An app can't move
 * anything in a widget, but the launcher moves what is in the layout [moving]. [still] is a picture to show instead.
 */
enum class SkyLayer(
    val dark: Int,
    val light: Int,
    val still: Int?,
    val moving: Int?,
) {
    SUN(0xFFFFD98A.toInt(), 0xFFFFF0C0.toInt(), R.drawable.sky_sun, null),
    SUN_RAYS(0xFFFFD98A.toInt(), 0xFFFFF0C0.toInt(), null, R.layout.moving_sun),
    STARS(0xFFDDE6FF.toInt(), 0xFFFFFFFF.toInt(), R.drawable.sky_stars, null),
    TWINKLING_STARS(
        0xFFDDE6FF.toInt(),
        0xFFFFFFFF.toInt(),
        R.drawable.sky_stars_twinkling,
        R.layout.moving_stars,
    ),
    CLOUD_PATCHES(
        0xFF7E9AB8.toInt(),
        0xFFFFFFFF.toInt(),
        R.drawable.sky_clouds_patches,
        R.layout.moving_clouds_patches,
    ),
    CLOUD_COVER(0xFF6F7F90.toInt(), 0xFFFFFFFF.toInt(), R.drawable.sky_clouds_cover, R.layout.moving_clouds_cover),
    FOG(0xFF7F8B96.toInt(), 0xFFFFFFFF.toInt(), R.drawable.sky_fog, R.layout.moving_fog),
    LIGHTNING(0xFFDDE0FF.toInt(), 0xFFFFFFFF.toInt(), null, R.layout.moving_lightning),
    RAIN_FAR(0xFFDCEBFA.toInt(), 0xFF4A6C8F.toInt(), R.drawable.sky_rain_far, R.layout.moving_rain_far),
    RAIN_NEAR(0xFFDCEBFA.toInt(), 0xFF4A6C8F.toInt(), R.drawable.sky_rain_near, R.layout.moving_rain_near),
    SNOW_FAR(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), R.drawable.sky_snow_far, R.layout.moving_snow_far),
    SNOW_NEAR(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), R.drawable.sky_snow_near, R.layout.moving_snow_near),
    WIND(0xFFDCEBFA.toInt(), 0xFF4A6C8F.toInt(), R.drawable.sky_wind, R.layout.moving_wind),
}

/** Its color on a dark and a light widget, and what is in it. */
data class Sky(
    val dark: Int,
    val light: Int,
    val layers: List<SkyLayer>,
    val isWindy: Boolean,
) {
    /** Adds the layers to the view [sky]. */
    fun paint(
        context: Context,
        views: RemoteViews,
        sky: Int,
        look: WidgetLook,
    ) {
        val isMoving = look.sky == SkyBackground.MOVING && maySkyMove(context)
        for (layer in layers) {
            val picture =
                when {
                    isMoving && layer.moving != null -> {
                        RemoteViews(context.packageName, layer.moving).also {
                            look.tintMoving(it, R.id.sky_layer, layer.dark, layer.light)
                            it.setFloat(R.id.sky_layer, "setRotation", tiltOf(layer))
                        }
                    }

                    layer.still != null -> {
                        RemoteViews(context.packageName, R.layout.sky_still).also {
                            it.setImageViewResource(R.id.sky_layer, layer.still)
                            look.tint(it, R.id.sky_layer, layer.dark, layer.light)
                        }
                    }

                    else -> {
                        continue
                    }
                }
            // The id lets the launcher keep a layer that is still there, whose movement would start over otherwise.
            views.addStableView(sky, picture, layer.ordinal)
        }
    }

    /** In degrees. Below zero, what falls goes to the right, as the wind does. */
    private fun tiltOf(layer: SkyLayer): Float =
        when (layer) {
            SkyLayer.RAIN_FAR, SkyLayer.RAIN_NEAR -> if (isWindy) -30f else -8f
            SkyLayer.SNOW_FAR -> if (isWindy) -50f else -14f
            SkyLayer.SNOW_NEAR -> if (isWindy) -56f else 6f
            else -> 0f
        }
}

/**
 * Not in battery saver, nor for someone who turned off all movement on the phone. Android tells a widget of neither, so a
 * change counts from the next time the widget is drawn, which is within the hour.
 */
private fun maySkyMove(context: Context): Boolean {
    val speed = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    return speed > 0 && !context.getSystemService(PowerManager::class.java).isPowerSaveMode
}

/** What the sky looks like in this weather, which is that of [now]. */
fun Weather.sky(now: Instant): Sky = skyOf(condition, isDay, isWindy = (hourAt(now)?.gusts ?: 0.0) >= STRONG_GUSTS)

/** What the sky mostly looks like on this day, or in this night. */
fun Day.sky(): Sky = skyOf(condition, isDay = !isNight, isWindy = false)

private fun skyOf(
    condition: Condition,
    isDay: Boolean,
    isWindy: Boolean,
): Sky {
    fun sky(
        dark: Long,
        light: Long,
        vararg layers: SkyLayer,
    ) = Sky(dark.toInt(), light.toInt(), if (isWindy) layers.toList() + SkyLayer.WIND else layers.toList(), isWindy)
    return when (condition) {
        Condition.CLEAR -> {
            if (isDay) {
                sky(0xFF14508F, 0xFFA9D3F7, SkyLayer.SUN, SkyLayer.SUN_RAYS)
            } else {
                sky(0xFF070D24, 0xFFBCC3E6, SkyLayer.STARS, SkyLayer.TWINKLING_STARS)
            }
        }

        Condition.PARTLY_CLOUDY -> {
            if (isDay) {
                sky(0xFF14416D, 0xFFACD0EE, SkyLayer.SUN, SkyLayer.SUN_RAYS, SkyLayer.CLOUD_PATCHES)
            } else {
                sky(0xFF0A1228, 0xFFBCC3E0, SkyLayer.STARS, SkyLayer.TWINKLING_STARS, SkyLayer.CLOUD_PATCHES)
            }
        }

        Condition.CLOUDY -> {
            sky(if (isDay) 0xFF34414E else 0xFF12171F, 0xFFC8D2DC, SkyLayer.CLOUD_COVER)
        }

        Condition.FOG -> {
            sky(if (isDay) 0xFF444D55 else 0xFF1B2026, 0xFFCDD4DA, SkyLayer.FOG)
        }

        Condition.POSSIBLE_RAIN, Condition.POSSIBLE_SNOW -> {
            val falling = if (condition == Condition.POSSIBLE_SNOW) SkyLayer.SNOW_FAR else SkyLayer.RAIN_FAR
            val behind = skyOf(Condition.PARTLY_CLOUDY, isDay, isWindy)
            behind.copy(layers = behind.layers + falling)
        }

        Condition.LIGHT_RAIN -> {
            sky(if (isDay) 0xFF263645 else 0xFF0D141C, 0xFFC8D4E0, SkyLayer.CLOUD_COVER, SkyLayer.RAIN_FAR)
        }

        Condition.RAIN -> {
            sky(
                if (isDay) 0xFF1D2B39 else 0xFF0A1017,
                0xFFC4D0DC,
                SkyLayer.CLOUD_COVER,
                SkyLayer.RAIN_FAR,
                SkyLayer.RAIN_NEAR,
            )
        }

        Condition.SNOW -> {
            sky(
                if (isDay) 0xFF314154 else 0xFF172131,
                0xFFBFD0E3,
                SkyLayer.CLOUD_COVER,
                SkyLayer.SNOW_FAR,
                SkyLayer.SNOW_NEAR,
            )
        }

        Condition.THUNDERSTORM -> {
            sky(
                if (isDay) 0xFF1B1D31 else 0xFF0D0E1B,
                0xFFC8CBDF,
                SkyLayer.CLOUD_COVER,
                SkyLayer.LIGHTNING,
                SkyLayer.RAIN_FAR,
                SkyLayer.RAIN_NEAR,
            )
        }
    }
}
