package vu.linh.weather

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.RectF
import android.os.PowerManager
import android.view.View
import android.view.ViewGroup
import android.view.animation.Transformation
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.ViewFlipper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlin.math.abs

private const val COLUMN = 180
private const val ROW = 170

@RunWith(RobolectricTestRunner::class)
// The oldest Android too: a widget may only call the view methods that version allows.
@Config(qualifiers = "xxhdpi", sdk = [31, 36])
class IconPackTest {
    private val context = RuntimeEnvironment.getApplication()
    private val store = WeatherStore(context).apply { hoursShown = 6 }
    private val waxing = Moon(100.0, isSouthern = false)

    private fun icons(moon: Moon?) = Condition.entries.map { it to moon }

    /** All icons of all packs, so that one sees them side by side. */
    private class Sheet(
        context: Context,
        private val isOnLight: Boolean,
        private val icons: List<Pair<Condition, Moon?>>,
    ) : View(context) {
        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(if (isOnLight) Color.WHITE else Color.BLACK)
            for ((row, pack) in IconPack.entries.withIndex()) {
                for ((column, icon) in icons.withIndex()) {
                    val (condition, moon) = icon
                    val picture = iconOf(context, pack.layersOf(context, condition, moon), isOnLight)
                    picture.setBounds(0, 0, 144, 144)
                    canvas.save()
                    canvas.translate(column * COLUMN + 18f, row * ROW + 13f)
                    picture.draw(canvas)
                    canvas.restore()
                }
            }
        }
    }

    @Test
    fun `every pack has every icon, day and night, dark and light`() {
        for (pack in IconPack.entries) {
            for ((condition, moon) in icons(null) + icons(waxing)) {
                for (isOnLight in listOf(false, true)) {
                    val picture = iconOf(context, pack.layersOf(context, condition, moon), isOnLight)
                    val bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
                    picture.setBounds(0, 0, 48, 48)
                    picture.draw(Canvas(bitmap))
                    val back = if (isOnLight) Color.WHITE else Color.BLACK
                    val seen = (0 until 48 * 48).count { isSeen(bitmap.getPixel(it % 48, it / 48), back) }
                    assertTrue("$pack $condition $moon light=$isOnLight $seen", seen > 100)
                }
            }
        }
        for (isOnLight in listOf(false, true)) {
            val moons = listOf(20.0, 60.0, 135.0, 180.0, 250.0).map { Condition.CLEAR to Moon(it, isSouthern = false) }
            val behindClouds =
                listOf(Condition.PARTLY_CLOUDY, Condition.POSSIBLE_RAIN, Condition.POSSIBLE_SNOW).map { it to waxing }
            val sheet = Sheet(context, isOnLight, icons(null) + behindClouds + moons)
            sheet.layout(0, 0, COLUMN * 18, ROW * IconPack.entries.size)
            sheet.saveScreenshot(if (isOnLight) "icon-packs-light" else "icon-packs-dark")
        }
    }

    /** Whether it differs from [back] by more than a little. */
    private fun isSeen(
        color: Int,
        back: Int,
    ): Boolean {
        val share = Color.alpha(color) / 255f
        val brightness = share * Color.luminance(color) + (1 - share) * Color.luminance(back)
        val (dark, light) = listOf(brightness, Color.luminance(back)).sorted()
        return (light + 0.05f) / (dark + 0.05f) > 1.4f
    }

    private fun show(
        condition: Condition,
        look: WidgetLook,
        isDay: Boolean = true,
        now: Instant = SAMPLE_TIME,
    ): View {
        val json = sample("forecast.json").replace("\"is_day\": 1", "\"is_day\": ${if (isDay) 1 else 0}")
        store.saveForecast(FetchedForecast(NEW_YORK.name, json, SAMPLE_TIME, condition))
        store.look = look
        val parent = FrameLayout(context)
        val widget = WeatherWidget.draw(context, now).apply(context, parent)
        parent.addView(widget)
        val density = context.resources.displayMetrics.density

        fun exactly(dp: Int) = View.MeasureSpec.makeMeasureSpec((dp * density).toInt(), View.MeasureSpec.EXACTLY)
        parent.measure(exactly(384), exactly(200))
        parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
        return widget
    }

    @Test
    fun `shows the chosen pack in the widget`() {
        for (pack in IconPack.entries) {
            val name = "widget-icons-${pack.name.lowercase()}"
            show(Condition.PARTLY_CLOUDY, WidgetLook(icons = pack)).saveScreenshot(name)
            show(Condition.PARTLY_CLOUDY, WidgetLook(WidgetTheme.LIGHT, icons = pack), isDay = false)
                .saveScreenshot("$name-light")
        }
    }

    @Test
    fun `moves every icon of every pack, and only when the person wants that`() {
        for (pack in IconPack.entries) {
            for (condition in Condition.entries) {
                val icon = show(condition, WidgetLook(icons = pack, movesIcons = true)).findViewById<View>(R.id.icon)
                assertTrue("$pack $condition", icon.movements().isNotEmpty())
                for (movement in icon.movements()) {
                    assertTrue("$pack $condition goes on", movement.isAutoStart)
                    assertNotNull("$pack $condition", movement.inAnimation)
                }
                val still = show(condition, WidgetLook(icons = pack))
                assertEquals("$pack $condition", 0, still.movements().size)
            }
        }
        val power = shadowOf(context.getSystemService(PowerManager::class.java))
        power.setIsPowerSaveMode(true)
        assertEquals(0, show(Condition.RAIN, WidgetLook(movesIcons = true)).movements().size)
    }

    /** Only their order says which picture belongs to which part. */
    @Test
    fun `has the parts in the order in which they are drawn`() {
        val parts = File("../art/packs.mjs").readText().substringAfter("PARTS = [").substringBefore("]")
        val drawn = Regex("\"(\\w+)\"").findAll(parts).map { it.groupValues[1] }.toList()
        assertEquals(drawn, IconPart.entries.map { it.name.lowercase() })
        for (array in listOf(R.array.icons_classic, R.array.icons_round_on_light)) {
            assertEquals(drawn.size, context.resources.obtainTypedArray(array).length())
        }
    }

    /** Of the hours on the widget from 3 PM on, which have a sunset, and from 5 AM on, which have a sunrise. */
    private fun sunMovements(): List<ViewFlipper> =
        listOf(5L, 19L).map { hours ->
            val look = WidgetLook(movesIcons = true)
            val widget = show(Condition.CLEAR, look, now = SAMPLE_TIME.plus(Duration.ofHours(hours)))
            val hour = widget.findViewById<ViewGroup>(R.id.hours).children().first { it.isSunEvent() }
            hour.movements().single()
        }

    private fun ViewGroup.children() = (0 until childCount).map(::getChildAt)

    private fun View.isSunEvent() =
        findViewById<TextView>(R.id.chance)?.text?.toString() in
            listOf(R.string.sunrise_label, R.string.sunset_label).map(context::getString)

    /** Where the middle of this picture is, in shares of its size from its top left corner, and how much of it shows. */
    private fun ViewFlipper.at(time: Long): Triple<Float, Float, Float> {
        val part = currentView
        inAnimation.initialize(part.width, part.height, width, height)
        inAnimation.startTime = 0
        val state = Transformation()
        inAnimation.getTransformation(time, state)
        assertEquals("keeps its size", 1f, state.matrix.mapRadius(1f), 0.001f)
        val middle = floatArrayOf(part.width / 2f, part.height / 2f)
        state.matrix.mapPoints(middle)
        return Triple(middle[0] / part.width, middle[1] / part.height, state.alpha)
    }

    @Test
    fun `the sun comes up from behind the horizon, and goes down behind it`() {
        val (setting, rising) = sunMovements()
        for (sun in listOf(setting, rising)) {
            // It goes down until just above the line of the horizon, at 34 of 48.
            val icon = sun.parent as View
            assertEquals(icon.height * 34 / 48f, sun.height.toFloat(), 1f)
            assertTrue("cuts off what is below", (sun.parent as ViewGroup).clipChildren)
        }
        assertTrue("above", setting.at(900).second == 0.5f && rising.at(3000).second == 0.5f)
        assertTrue("half way", setting.at(2300).second in 0.8f..1.1f && rising.at(1300).second in 0.8f..1.1f)
        assertTrue("below", setting.at(3599).second > 1.38f && rising.at(1).second > 1.38f)
    }

    @Test
    fun `drops fall one after the other, each until it is gone at the bottom`() {
        for ((condition, round) in listOf(Condition.RAIN to 1000L, Condition.SNOW to 2400L)) {
            val icon =
                show(
                    condition,
                    WidgetLook(icons = IconPack.LINES, movesIcons = true),
                ).findViewById<View>(R.id.icon)
            val drops = icon.movements().dropLast(1)
            assertEquals(5, drops.size)
            val lowest = drops.map { drop -> (0 until round step 10).maxBy { drop.at(it).second } }
            assertEquals("$condition", 5, lowest.map { it / (round / 5) }.distinct().size)
            for ((drop, time) in drops.zip(lowest)) assertEquals("$condition", 0f, drop.at(time).third, 0.1f)
        }
    }

    @Test
    fun `each moving picture is as large and in the same place on a see-through widget`() {
        /** The part of the icon that each of its moving pictures fills, in 48ths. */
        fun placesIn(
            condition: Condition,
            transparency: Int,
        ): List<RectF> {
            val look = WidgetLook(icons = IconPack.SIMPLE, movesIcons = true, transparency = transparency)
            return show(condition, look).findViewById<View>(R.id.icon).movements().map { movement ->
                val picture = (movement.currentView as ImageView).drawable
                val bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
                picture.setBounds(0, 0, 192, 192)
                picture.draw(Canvas(bitmap))
                // Without the shadow, which is fainter.
                val seen = (0 until 192 * 192).filter { Color.alpha(bitmap.getPixel(it % 192, it / 192)) > 200 }
                assertTrue("$condition is not empty", seen.isNotEmpty())
                val (columns, rows) = seen.map { it % 192 / 4f } to seen.map { it / 192 / 4f }
                RectF(columns.min(), rows.min(), columns.max(), rows.max())
            }
        }
        for (condition in listOf(Condition.RAIN, Condition.SNOW, Condition.THUNDERSTORM)) {
            val places = placesIn(condition, transparency = 0).zip(placesIn(condition, transparency = 100))
            assertTrue(places.size > 5)
            for ((solid, seeThrough) in places) {
                assertEquals("$condition", solid.centerX(), seeThrough.centerX(), 1f)
                assertEquals("$condition", solid.centerY(), seeThrough.centerY(), 1f)
                assertEquals("$condition", solid.height(), seeThrough.height(), 2f)
            }
        }
        show(
            Condition.RAIN,
            WidgetLook(movesIcons = true, transparency = 100),
        ).saveScreenshot("widget-icons-moving-see-through")
    }

    @Test
    fun `lightning strikes down step by step, then flickers`() {
        for (pack in IconPack.entries) {
            val icon =
                show(
                    Condition.THUNDERSTORM,
                    WidgetLook(icons = pack, movesIcons = true),
                ).findViewById<View>(R.id.icon)
            val bolt = icon.movements().takeLast(4)

            /** Which steps show, of which the last is the whole bolt. */
            fun seenAt(time: Long) = bolt.indices.filter { bolt[it].at(time).third > 0.5f }
            assertEquals(
                "$pack",
                listOf(listOf(0), listOf(1), listOf(2), listOf(3)),
                listOf(60L, 170L, 280L, 400L).map(::seenAt),
            )
            val shown = (400L..1400L step 10).map { seenAt(it).size }
            assertEquals("$pack flashes", 3, shown.indices.drop(1).count { shown[it] > shown[it - 1] })
            assertEquals("$pack", emptyList<Int>(), seenAt(1900))
        }
    }

    @Test
    fun `every movement begins again where it ended`() {
        val icons = Condition.entries.map { show(it, WidgetLook(movesIcons = true)) }
        val night = show(Condition.CLEAR, WidgetLook(movesIcons = true), isDay = false)
        val halos =
            listOf(IconPack.GLASS, IconPack.LINES).flatMap { pack ->
                listOf(Condition.CLEAR, Condition.PARTLY_CLOUDY).map {
                    show(it, WidgetLook(icons = pack, movesIcons = true))
                }
            }
        val movements =
            (icons + night + halos).flatMap { it.findViewById<View>(R.id.icon).movements() } + sunMovements()
        for (flipper in movements) {
            val animation = flipper.inAnimation
            val part = flipper.currentView as ImageView
            animation.initialize(part.width, part.height, flipper.width, flipper.height)
            animation.startTime = 0

            /** How far the part is moved and turned, and how much of it shows. */
            fun at(time: Long): List<Float> {
                val state = Transformation()
                animation.getTransformation(time, state)
                val point = floatArrayOf(part.width.toFloat(), part.height / 2f)
                state.matrix.mapPoints(point)
                return listOf(point[0] / part.width, point[1] / part.height, state.alpha)
            }
            val length = flipper.flipInterval.toLong()
            val moments = (0..200).map { at(length * it / 200) }
            assertTrue("moves", moments.distinct().size > 2)
            assertFalse("is over when it begins again", animation.getTransformation(length + 1, Transformation()))
            val (first, last) = moments.first() to moments.last()
            val isUnseen = first[2] == 0f && last[2] == 0f
            // By one of the eight rays.
            val isTurned = first[1] != last[1] && last[2] == 1f
            assertTrue("$first $last", isUnseen || isTurned || first.zip(last).all { (a, b) -> abs(a - b) < 0.02f })
        }
        assertFalse(movements.isEmpty())
    }
}
