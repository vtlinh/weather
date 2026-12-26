package vu.linh.weather

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.view.animation.Animation
import android.view.animation.Transformation
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
// The oldest Android too: a widget may only call the view methods that version allows.
@Config(qualifiers = "xxhdpi", sdk = [31, 36])
class SkyTest {
    private val context = RuntimeEnvironment.getApplication()
    private val store =
        WeatherStore(context).apply {
            hoursShown = 6
            showsChanceOfRain = true
        }

    private fun save(
        condition: Condition,
        isDay: Boolean = true,
        gusts: Int = 10,
    ) {
        val json =
            sample("forecast.json")
                .replace("\"is_day\": 1", "\"is_day\": ${if (isDay) 1 else 0}")
                .replace(Regex("(\"wind_gusts_10m\": \\[)[^]]*]")) { match ->
                    val count = match.value.count { it == ',' } + 1
                    match.groupValues[1] + List(count) { gusts }.joinToString() + "]"
                }
        store.saveForecast(FetchedForecast(NEW_YORK.name, json, SAMPLE_TIME, condition))
    }

    private fun show(
        sky: SkyBackground = SkyBackground.MOVING,
        theme: WidgetTheme = WidgetTheme.DARK,
    ): View {
        store.look = WidgetLook(theme, sky = sky)
        val parent = FrameLayout(context)
        val widget = WeatherWidget.draw(context, SAMPLE_TIME).apply(context, parent)
        parent.addView(widget)
        parent.layOut()
        return widget
    }

    private fun View.layOut() {
        val density = resources.displayMetrics.density

        fun exactly(dp: Int) = View.MeasureSpec.makeMeasureSpec((dp * density).toInt(), View.MeasureSpec.EXACTLY)
        measure(exactly(384), exactly(200))
        layout(0, 0, measuredWidth, measuredHeight)
    }

    private fun View.draw(): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }

    private fun View.layers(): List<ViewGroup> {
        val sky = findViewById<ViewGroup>(R.id.sky)
        return (0 until sky.childCount).map { sky.getChildAt(it) as ViewGroup }
    }

    private fun skyLayers() = checkNotNull(store.forecast).weather.sky(SAMPLE_TIME).layers

    private fun ViewGroup.picture() = findViewById<ImageView>(R.id.sky_picture)

    private fun skies() = Condition.entries.flatMap { listOf(it to true, it to false) }

    @Test
    fun `shows every weather, dark and light`() {
        for ((condition, isDay) in skies()) {
            save(condition, isDay)
            val name = "sky-${condition.name.lowercase()}-${if (isDay) "day" else "night"}"
            for (theme in listOf(WidgetTheme.DARK, WidgetTheme.LIGHT)) {
                val widget = show(theme = theme)
                assertEquals(name, skyLayers().size, widget.layers().size)
                widget.saveScreenshot("$name-${theme.name.lowercase()}")
            }
        }
        for (condition in listOf(Condition.CLOUDY, Condition.RAIN, Condition.SNOW)) {
            save(condition, gusts = 70)
            val widget = show()
            assertTrue(SkyLayer.WIND in skyLayers())
            widget.saveScreenshot("sky-${condition.name.lowercase()}-windy")
        }
    }

    @Test
    fun `the widget stays readable on every sky`() {
        for ((condition, isDay) in skies()) {
            save(condition, isDay)
            for (theme in listOf(WidgetTheme.DARK, WidgetTheme.LIGHT)) {
                val widget = show(SkyBackground.STILL, theme) as ViewGroup

                fun colorOf(id: Int) = widget.findViewById<TextView>(id).currentTextColor
                val large = colorOf(R.id.temperature)
                val small = listOf(R.id.day, R.id.chance).map(::colorOf)
                // Without the texts and icons, which are last.
                widget.getChildAt(widget.childCount - 1).visibility = View.INVISIBLE
                val picture = widget.draw()
                val sample =
                    (0 until picture.width step 7).flatMap { x ->
                        (0 until picture.height step 7).map { picture.getPixel(x, it) }
                    }

                /** Of all but the least readable fiftieth: a drop or star is no bigger than a letter's stroke. */
                fun least(color: Int): Float = sample.map { contrast(color, it) }.sorted()[sample.size / 50]
                val case = "$condition day=$isDay $theme"
                assertTrue("$case ${least(large)}", least(large) >= 4.5)
                for (color in small) assertTrue("$case, small ${least(color)}", least(color) >= 3.0)
            }
        }
    }

    private fun contrast(
        one: Int,
        other: Int,
    ): Float {
        val (dark, light) = listOf(Color.luminance(one), Color.luminance(other)).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    @Test
    fun `moves without end or seam`() {
        val seen = mutableSetOf<SkyLayer>()
        for ((condition, isDay) in skies()) {
            save(condition, isDay, gusts = 70)
            val widget = show()
            widget.draw()
            for ((layer, view) in skyLayers().zip(widget.layers())) {
                if (layer.moving == R.layout.sky_still) continue
                seen += layer
                val picture = view.picture()
                val animation = checkNotNull(picture.animation) { "$layer moves" }
                assertEquals(Animation.INFINITE, animation.repeatCount)
                val tile = picture.drawable as? BitmapDrawable ?: continue
                val moved = Transformation()
                animation.getTransformation(animation.startTime + animation.duration - 1, moved)
                val values = FloatArray(9).also(moved.matrix::getValues)
                for ((distance, size) in listOf(values[2] to tile.intrinsicWidth, values[5] to tile.intrinsicHeight)) {
                    // The last millisecond is still missing.
                    val missing = size * 5f / animation.duration
                    val tiles = distance / size
                    assertTrue("$layer moves $distance of $size", abs(tiles - tiles.roundToInt()) * size <= missing + 1)
                    assertTrue("$layer goes down or to the right", distance >= 0)
                }
                assertTrue("$layer moves", !moved.matrix.isIdentity || layer == SkyLayer.TWINKLING_STARS)
            }
        }
        assertEquals(SkyLayer.entries.filter { it.moving != R.layout.sky_still }.toSet(), seen)
    }

    @Test
    fun `is still when the person wants that, saves the battery or turned off movement`() {
        save(Condition.RAIN)

        fun moves(sky: SkyBackground): Boolean {
            val widget = show(sky)
            widget.draw()
            return widget.layers().any { it.picture().animation != null }
        }
        assertTrue(moves(SkyBackground.MOVING))
        assertFalse(moves(SkyBackground.STILL))
        assertFalse(moves(SkyBackground.OFF))

        val power = shadowOf(context.getSystemService(PowerManager::class.java))
        power.setIsPowerSaveMode(true)
        assertFalse(moves(SkyBackground.MOVING))
        power.setIsPowerSaveMode(false)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertFalse(moves(SkyBackground.MOVING))
    }

    @Test
    fun `goes on moving when the widget is redrawn, and changes with the weather`() {
        save(Condition.LIGHT_RAIN)
        val widget = show()
        widget.draw()
        val rain = widget.layers().last().picture()
        val movement = rain.animation
        assertNotNull(movement)
        WeatherWidget.draw(context, SAMPLE_TIME).reapply(context, widget)
        assertSame(rain, widget.layers().last().picture())
        assertSame(movement, rain.animation)

        save(Condition.SNOW)
        WeatherWidget.draw(context, SAMPLE_TIME).reapply(context, widget)
        assertEquals(3, widget.layers().size)
        store.look = WidgetLook()
        WeatherWidget.draw(context, SAMPLE_TIME).reapply(context, widget)
        assertEquals(View.GONE, widget.findViewById<View>(R.id.sky).visibility)
    }

    @Test
    fun `shows a color until there is weather`() {
        store.pickCity(NEW_YORK)
        assertEquals(View.GONE, show().findViewById<View>(R.id.sky).visibility)
    }
}
