package vu.linh.weather

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.RotateDrawable
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers
import kotlin.math.abs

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

    private fun View.layOut(width: Int = 384) {
        val density = resources.displayMetrics.density

        fun exactly(dp: Int) = View.MeasureSpec.makeMeasureSpec((dp * density).toInt(), View.MeasureSpec.EXACTLY)
        measure(exactly(width), exactly(200))
        layout(0, 0, measuredWidth, measuredHeight)
    }

    private fun View.draw(): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { draw(Canvas(it)) }

    private fun View.layers(): List<View> {
        val sky = findViewById<ViewGroup>(R.id.sky)
        return (0 until sky.childCount).map(sky::getChildAt)
    }

    private fun skyLayers() = checkNotNull(store.forecast).weather.sky(SAMPLE_TIME).layers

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
                val warning =
                    if (theme == WidgetTheme.DARK) R.color.widget_warning_on_sky else R.color.widget_warning_light
                val small = listOf(R.id.day, R.id.chance).map(::colorOf) + context.getColor(warning)
                // Only the background, without the texts and icons over it.
                for (index in 1 until widget.childCount) widget.getChildAt(index).visibility = View.INVISIBLE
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

    /** The middle of the layer, which is where the widget shows it, that far into its movement. */
    private fun ProgressBar.pictureAt(level: Int): Bitmap {
        indeterminateDrawable.level = level
        val density = resources.displayMetrics.density
        val picture = Bitmap.createBitmap((400 * density).toInt(), (200 * density).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        canvas.drawColor(Color.BLACK)
        canvas.translate((picture.width - width) / 2f, (picture.height - height) / 2f)
        indeterminateDrawable.draw(canvas)
        return picture
    }

    /** Of squares of 4dp, in which less than a dp makes no difference. */
    private fun Bitmap.brightness(): List<Int> {
        val side = width / 100
        return (0 until width step side).flatMap { x ->
            (0 until height step side).map { y ->
                IntArray(side * side).also { getPixels(it, 0, side, x, y, side, side) }.sumOf(Color::green) / side
            }
        }
    }

    @Test
    fun `every movement ends where it began`() {
        val seen = mutableSetOf<Int>()
        for ((condition, isDay) in skies()) {
            save(condition, isDay, gusts = 70)
            for ((name, layer) in skyLayers().zip(show().layers())) {
                if (layer !is ProgressBar) continue
                val first = layer.pictureAt(0)
                val last = layer.pictureAt(10_000)
                val halfway = layer.pictureAt(5_000)
                seen += (layer.indeterminateDrawable as? RotateDrawable)?.toDegrees?.toInt() ?: continue

                fun differenceTo(other: Bitmap) =
                    first.brightness().zip(other.brightness()) { one, another -> abs(one - another) }.average()
                val case = "$name, $condition day=$isDay: ${differenceTo(halfway)}, ${differenceTo(last)}"
                // Android draws nothing of too small a turn, and the picture would stand still for a while.
                for (level in 0 until 10_000 step 1_000) {
                    val now = layer.pictureAt(level)
                    assertFalse("$case moves at $level", now.sameAs(layer.pictureAt(level + 1_000)))
                }
                assertTrue("$case ends as it began", differenceTo(last) < differenceTo(halfway) / 5)
            }
        }
        assertTrue("turning, and as good as straight", seen == setOf(0, 30))
    }

    @Test
    fun `reaches the edges of a widget as wide as a phone on its side`() {
        for (condition in listOf(Condition.FOG, Condition.THUNDERSTORM, Condition.SNOW)) {
            save(condition, gusts = 70)
            val widget = show()
            widget.layOut(width = 960)
            for ((name, layer) in skyLayers().zip(widget.layers())) {
                val turning = (layer as ProgressBar).indeterminateDrawable as? RotateDrawable ?: continue
                // A color instead of the picture, which has gaps of its own.
                turning.drawable = ColorDrawable(Color.RED)
                turning.setBounds(0, 0, layer.width, layer.height)
                for (level in listOf(0, 10_000)) {
                    turning.level = level
                    val picture = Bitmap.createBitmap(widget.width, widget.height, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(picture)
                    canvas.translate(layer.left.toFloat(), layer.top.toFloat())
                    canvas.concat(layer.matrix)
                    turning.draw(canvas)
                    for (x in listOf(0, picture.width - 1)) {
                        for (y in listOf(0, picture.height - 1)) {
                            assertTrue("$name $condition $level $x $y", Color.red(picture.getPixel(x, y)) > 0)
                        }
                    }
                }
            }
        }
    }

    private fun View.isMoving() = layers().any { it is ProgressBar }

    @Test
    fun `is still when the person wants that, saves the battery or turned off movement`() {
        save(Condition.RAIN)
        assertTrue(show(SkyBackground.MOVING).isMoving())
        assertFalse(show(SkyBackground.STILL).isMoving())
        assertFalse(show(SkyBackground.OFF).isMoving())

        val power = shadowOf(context.getSystemService(PowerManager::class.java))
        power.setIsPowerSaveMode(true)
        assertFalse(show(SkyBackground.MOVING).isMoving())
        power.setIsPowerSaveMode(false)
        Settings.Global.putFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        assertFalse(show(SkyBackground.MOVING).isMoving())
    }

    @Test
    fun `goes on moving after the launcher took the widget off the screen and put it back`() {
        save(Condition.THUNDERSTORM)
        val widget = show()
        val activity = Robolectric.setupActivity(Activity::class.java)
        val pages = List(2) { FrameLayout(activity) }
        activity.setContentView(LinearLayout(activity).apply { pages.forEach(::addView) })

        fun levelsAfter(time: Long): List<Int> {
            // Android itself sets it at every frame that it draws. Here nothing does.
            val attachInfo = ReflectionHelpers.getField<Any>(widget, "mAttachInfo")
            ReflectionHelpers.setField(attachInfo, "mDrawingTime", SystemClock.uptimeMillis() + time)
            return widget.layers().filterIsInstance<ProgressBar>().map {
                it.draw(Canvas(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)))
                it.indeterminateDrawable.level
            }
        }
        for (page in pages) {
            (widget.parent as ViewGroup).removeView(widget)
            page.addView(widget)
            shadowOf(Looper.getMainLooper()).idle()
            val before = levelsAfter(0)
            val after = levelsAfter(100)
            assertEquals(4, after.size)
            assertTrue("$before to $after", before.zip(after).all { (one, other) -> one != other })
        }
    }

    @Test
    fun `lightning is nothing but a short flash`() {
        save(Condition.THUNDERSTORM)
        val lightning = show().layers()[skyLayers().indexOf(SkyLayer.LIGHTNING)] as ProgressBar
        val lit = (0..10_000 step 10).filter { Color.green(lightning.pictureAt(it).getPixel(0, 0)) > 0 }
        assertTrue("${lit.first()}", lit.first() > 9_500)
    }

    @Test
    fun `keeps its layers when the widget is redrawn, and changes them with the weather`() {
        save(Condition.LIGHT_RAIN)
        val widget = show()
        val rain = widget.layers().last()
        WeatherWidget.draw(context, SAMPLE_TIME).reapply(context, widget)
        assertSame(rain, widget.layers().last())

        save(Condition.SNOW)
        WeatherWidget.draw(context, SAMPLE_TIME).reapply(context, widget)
        assertEquals(skyLayers().size, widget.layers().size)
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
