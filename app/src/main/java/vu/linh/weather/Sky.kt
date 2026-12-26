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
 * What can be in the sky, from back to front. [picture] fills the widget, tinted [dark] or [light] as its theme is.
 * An app can't move anything in a widget, but the launcher runs the animation that the layout [moving] has.
 */
enum class SkyLayer(
    val picture: Int,
    val dark: Int,
    val light: Int,
    val moving: Int = R.layout.sky_still,
    val isSeenStill: Boolean = true,
) {
    SUN(R.drawable.sky_sun, 0xFFFFD98A.toInt(), 0xFFFFF0C0.toInt(), R.layout.sky_glow),
    STARS(R.drawable.sky_stars, 0xFFDDE6FF.toInt(), 0xFFFFFFFF.toInt()),
    TWINKLING_STARS(R.drawable.sky_stars_twinkling, 0xFFDDE6FF.toInt(), 0xFFFFFFFF.toInt(), R.layout.sky_glow),
    CLOUD_PATCHES(R.drawable.sky_clouds_patches, 0xFF7E9AB8.toInt(), 0xFFFFFFFF.toInt(), R.layout.sky_drift),
    CLOUD_COVER(R.drawable.sky_clouds_cover, 0xFF6F7F90.toInt(), 0xFFFFFFFF.toInt(), R.layout.sky_drift),
    FOG(R.drawable.sky_fog, 0xFF7F8B96.toInt(), 0xFFFFFFFF.toInt(), R.layout.sky_drift),
    RAIN_FAR(R.drawable.sky_rain_far, 0xFFDCEBFA.toInt(), 0xFF4A6C8F.toInt(), R.layout.sky_rain_far),
    RAIN_NEAR(R.drawable.sky_rain_near, 0xFFDCEBFA.toInt(), 0xFF4A6C8F.toInt(), R.layout.sky_rain_near),
    SNOW_FAR(R.drawable.sky_snow_far, 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), R.layout.sky_snow_far),
    SNOW_NEAR(R.drawable.sky_snow_near, 0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), R.layout.sky_snow_near),
    WIND(R.drawable.sky_wind, 0xFFDCEBFA.toInt(), 0xFF4A6C8F.toInt(), R.layout.sky_blow),
    LIGHTNING(
        R.drawable.sky_lightning,
        0xFFDDE0FF.toInt(),
        0xFFFFFFFF.toInt(),
        R.layout.sky_flash,
        isSeenStill = false,
    ),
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
        for (layer in layers.filter { isMoving || it.isSeenStill }) {
            val picture = RemoteViews(context.packageName, if (isMoving) layer.moving else R.layout.sky_still)
            picture.setImageViewResource(R.id.sky_picture, layer.picture)
            look.tint(picture, R.id.sky_picture, layer.dark, layer.light)
            if (isMoving) picture.setFloat(R.id.sky_layer, "setRotation", tiltOf(layer))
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
                sky(0xFF14508F, 0xFFA9D3F7, SkyLayer.SUN)
            } else {
                sky(0xFF070D24, 0xFFBCC3E6, SkyLayer.STARS, SkyLayer.TWINKLING_STARS)
            }
        }

        Condition.PARTLY_CLOUDY -> {
            if (isDay) {
                sky(0xFF14416D, 0xFFACD0EE, SkyLayer.SUN, SkyLayer.CLOUD_PATCHES)
            } else {
                sky(0xFF0A1228, 0xFFBCC3E0, SkyLayer.STARS, SkyLayer.TWINKLING_STARS, SkyLayer.CLOUD_PATCHES)
            }
        }

        Condition.CLOUDY -> {
            sky(if (isDay) 0xFF34414E else 0xFF12171F, 0xFFBCC8D3, SkyLayer.CLOUD_COVER)
        }

        Condition.FOG -> {
            sky(if (isDay) 0xFF444D55 else 0xFF1B2026, 0xFFC6CDD3, SkyLayer.FOG)
        }

        Condition.LIGHT_RAIN -> {
            sky(if (isDay) 0xFF263645 else 0xFF0D141C, 0xFFBCCAD8, SkyLayer.CLOUD_COVER, SkyLayer.RAIN_FAR)
        }

        Condition.RAIN -> {
            sky(
                if (isDay) 0xFF1D2B39 else 0xFF0A1017,
                0xFFB4C3D1,
                SkyLayer.CLOUD_COVER,
                SkyLayer.RAIN_FAR,
                SkyLayer.RAIN_NEAR,
            )
        }

        Condition.SNOW -> {
            sky(
                if (isDay) 0xFF314154 else 0xFF172131,
                0xFFAFC1D6,
                SkyLayer.CLOUD_COVER,
                SkyLayer.SNOW_FAR,
                SkyLayer.SNOW_NEAR,
            )
        }

        Condition.THUNDERSTORM -> {
            sky(
                if (isDay) 0xFF1B1D31 else 0xFF0D0E1B,
                0xFFB5B9D0,
                SkyLayer.CLOUD_COVER,
                SkyLayer.LIGHTNING,
                SkyLayer.RAIN_FAR,
                SkyLayer.RAIN_NEAR,
            )
        }
    }
}
