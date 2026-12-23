package vu.linh.weather

import android.appwidget.AppWidgetManager
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
// The oldest Android too: a widget may only call the view methods that version allows.
@Config(qualifiers = "xxhdpi", sdk = [31, 36])
class WeatherWidgetTest {
    private val context = RuntimeEnvironment.getApplication()
    private val store = WeatherStore(context)

    @Test
    fun `shows the place, the current weather and three days`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        assertEquals(
            listOf("New York, NY", "25°") +
                listOf("Wed", "32°24°", "Thu", "31°25°", "Fri", "27°23°"),
            draw(400f, 118f, "widget").shownTexts(),
        )
    }

    @Test
    fun `shows Fahrenheit when chosen, from the exact temperature`() {
        store.temperatureUnit = TemperatureUnit.FAHRENHEIT
        store.hoursShown = 6
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val texts = draw(400f, 182f, "widget-fahrenheit").shownTexts()
        // 24.6 °C is 76 °F, while the 25 °C it rounds to is 77 °F.
        assertEquals("76°", texts[1])
        assertTrue(texts.toString(), "73°" in texts)
    }

    @Test
    fun `fits every size without clipping`() {
        // The widest texts: two-digit frost and a long name.
        store.saveForecast(
            FetchedForecast("Llanfairpwllgwyngyll, United Kingdom", sample("forecast.json"), SAMPLE_TIME),
        )
        val frost = SAMPLE_TIME.plus(Duration.ofDays(4))
        for ((width, height) in listOf(
            220 to 50,
            250 to 70,
            330 to 100,
            384 to 100,
            400 to 200,
            600 to 300,
        )) {
            val widget = draw(width.toFloat(), height.toFloat(), "widget-${width}x$height", frost)
            widget.assertNothingClipped("${width}x$height")
        }
    }

    @Test
    fun `shows what is seen now as today's weather, while it is current`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME, Condition.CLEAR))
        assertEquals(listOf("Clear", "Clear", "Partly cloudy", "Rain"), draw(400f, 118f, "widget-observed").icons())
        val later = SAMPLE_TIME.plus(Duration.ofHours(4))
        assertEquals("Light rain", draw(400f, 118f, "widget-observed-old", later).icons()[1])
    }

    private fun View.icons() =
        descendants().filterIsInstance<ImageView>().filter { it.isShownIn(this) }.mapNotNull { it.contentDescription }

    /** The arrows shown, and what the widget shows first after a tap on one. */
    private fun arrowsOf(
        width: Float,
        start: Start = Start(),
    ): Map<Int, Start> {
        val arrows = mutableMapOf<Int, Start>()
        WeatherWidget.draw(context, width, SAMPLE_TIME, start) { arrow, next -> arrows[arrow] = next }
        return arrows
    }

    private fun View.columnsIn(line: Int) = findViewById<ViewGroup>(line).childCount

    @Test
    fun `keeps the days on one line, with arrows when they don't all fit`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        // Days wanted, the widget's size, and the days shown at once.
        val cases =
            listOf(
                Triple(1, 384 to 100, 1),
                Triple(4, 384 to 100, 4),
                Triple(7, 384 to 100, 3),
                Triple(14, 600 to 200, 6),
                Triple(4, 220 to 100, 3),
            )
        for ((days, size, shown) in cases) {
            store.daysShown = days
            val (width, height) = size
            val widget = draw(width.toFloat(), height.toFloat(), "widget-$days-days")
            assertEquals("$days days", shown, widget.columnsIn(R.id.days))
            assertEquals("$days days", shown < days, R.id.later_days in arrowsOf(width.toFloat()))
            widget.assertNothingClipped("$days days")
        }
    }

    @Test
    fun `the arrows loop through every day, and leave the hours where they are`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.daysShown = 7
        store.hoursShown = 24
        // Three at a time, and the last three to fill the line.
        for ((arrow, order) in mapOf(R.id.later_days to listOf(3, 4, 0), R.id.earlier_days to listOf(4, 1, 0))) {
            var start = Start(hour = 6)
            for (day in order) {
                start = arrowsOf(384f, start).getValue(arrow)
                assertEquals(Start(day, 6), start)
            }
        }
        val turned = draw(384f, 182f, "widget-turned", start = Start(day = 3, hour = 6))
        assertEquals("Sat", turned.findViewById<ViewGroup>(R.id.days).shownTexts().first())
        turned.assertNothingClipped("turned")
    }

    @Test
    fun `an arrow on the home screen turns the widget`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), Instant.now()))
        store.daysShown = 7
        val manager = shadowOf(AppWidgetManager.getInstance(context))
        val id = manager.createWidget(WeatherWidget::class.java, R.layout.widget)
        WeatherWidget.redrawAll(context)

        fun view() = manager.getViewFor(id)

        fun firstDay() = view().findViewById<ViewGroup>(R.id.days).shownTexts().firstOrNull()
        val today = firstDay()
        view().findViewById<View>(R.id.later_days).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertNotEquals(today, firstDay())
    }

    @Test
    fun `shows every day even when the launcher reports a tiny size`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val texts = WeatherWidget.draw(context, 1f, SAMPLE_TIME).apply(context, FrameLayout(context)).shownTexts()
        assertEquals(listOf("New York, NY", "25°", "Wed", "32°24°", "Thu", "31°25°", "Fri", "27°23°"), texts)
    }

    @Test
    fun `adds a line of hours, a chosen step apart`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        for ((hours, width, shown) in listOf(
            Triple(3, 384, 3),
            Triple(6, 384, 6),
            Triple(24, 384, 6),
            Triple(24, 220, 6),
        )) {
            store.hoursShown = hours
            val widget = draw(width.toFloat(), 180f, "widget-$hours-hours-$width")
            assertEquals("$hours hours at $width", shown, widget.columnsIn(R.id.hours))
            widget.assertNothingClipped("$hours hours at $width")
        }
        store.hoursShown = 4
        store.hourStep = 3
        val line = draw(384f, 180f, "widget-every-3-hours").findViewById<ViewGroup>(R.id.hours)
        assertEquals(
            listOf("12 PM", "3 PM", "6 PM", "9 PM"),
            line.shownTexts().filterIndexed { index, _ ->
                index % 2 ==
                    0
            },
        )
    }

    @Test
    fun `lines up at both sides`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.hoursShown = 6
        val widget = draw(384f, 182f, "widget-sides")
        val side = 18 * context.resources.displayMetrics.density
        val texts = widget.shownTextViews()

        fun View.leftInWidget(): Float = if (this === widget) 0f else left + (parent as View).leftInWidget()
        val lefts = texts.map { it.leftInWidget() + it.totalPaddingLeft + it.layout.getLineLeft(0) }
        val rights = texts.map { it.leftInWidget() + it.totalPaddingLeft + it.layout.getLineRight(0) }
        assertEquals("the place, the first hour and its temperature", 3, lefts.count { abs(it - side) < 2 })
        assertEquals(
            "the last day and hour, and their temperatures",
            4,
            rights.count {
                abs(it - (widget.width - side)) <
                    2
            },
        )
    }

    @Test
    fun `shows home only in another state or country`() {
        val clear = FetchedForecast("Boston, MA", sample("forecast.json"), SAMPLE_TIME, Condition.CLEAR)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.home = Place("Boston, MA", 42.36, -71.06)
        store.saveHomeForecast(clear)
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        assertFalse("Home 25°" in draw(384f, 100f, "widget-picked").shownTexts())

        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val away = draw(384f, 100f, "widget-away")
        assertTrue("Home 25°" in away.shownTexts())
        away.assertNothingClipped("away")
        store.showsHome = false
        assertFalse("Home 25°" in draw(384f, 100f, "widget-home-off").shownTexts())
        store.showsHome = true
        store.savePhonePlace(Place("Worcester, MA", 42.26, -71.8))
        assertFalse("Home 25°" in draw(384f, 100f, "widget-near-home").shownTexts())
    }

    @Test
    fun `keeps days and hours apart beside the arrows`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.daysShown = 5
        store.hoursShown = 12
        for (width in listOf(250f, 340f, 384f)) {
            val widget = draw(width, 182f, "widget-apart-${width.toInt()}")
            val gap = 3 * widget.resources.displayMetrics.density
            widget.assertApart(R.id.days, R.id.temperatures, gap)
            widget.assertApart(R.id.days, R.id.time, gap)
            widget.assertApart(R.id.hours, R.id.time, gap)
        }
    }

    @Test
    fun `says when the current weather is from once it is old`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val place = draw(400f, 118f, "widget-old", SAMPLE_TIME.plus(Duration.ofHours(4))).shownTexts().first()
        assertTrue(place, place.startsWith("New York, NY · "))
    }

    @Test
    fun `shows the forecast for this hour when new weather comes seldom`() {
        store.refreshEvery = Duration.ofHours(24)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME, Condition.CLEAR))
        val widget = draw(400f, 118f, "widget-seldom", SAMPLE_TIME.plus(Duration.ofHours(5)))
        assertEquals(listOf("New York, NY", "17°"), widget.shownTexts().take(2))
        assertEquals(listOf("Clear", "Clear"), widget.icons().take(2))
        val rainy = draw(400f, 118f, "widget-seldom-rain", SAMPLE_TIME.plus(Duration.ofHours(2)))
        assertEquals(listOf("Light rain", "Light rain"), rainy.icons().take(2))
    }

    @Test
    fun `asks for a place, then waits for its weather`() {
        assertEquals(listOf("Tap to choose a place"), draw(400f, 118f, "widget-new").shownTexts())
        store.pickCity(NEW_YORK)
        assertEquals(listOf("No weather yet. Tap to check."), draw(400f, 118f, "widget-waiting").shownTexts())
    }

    @Test
    fun `replaces the message with the weather in the widget already shown`() {
        val widget = WeatherWidget.draw(context, now = SAMPLE_TIME).apply(context, FrameLayout(context))
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        WeatherWidget.draw(context, now = SAMPLE_TIME).reapply(context, widget)
        assertEquals(listOf("New York, NY", "25°", "Wed"), widget.shownTexts().take(3))
    }

    @Test
    fun `draws every condition`() {
        val codes = mapOf(0 to 0, 2 to 0, 3 to 1, 45 to 1, 61 to 1, 63 to 1, 71 to 1, 95 to 1)
        for ((code, isDay) in codes + mapOf(1 to 1, 80 to 1)) {
            val json = sample("forecast.json").replace("\"weather_code\": 3,", "\"weather_code\": $code,")
            store.saveForecast(
                FetchedForecast("Code $code", json.replace("\"is_day\": 1", "\"is_day\": $isDay"), SAMPLE_TIME),
            )
            draw(400f, 118f, "condition-$code")
        }
    }

    private fun draw(
        width: Float,
        height: Float,
        screenshot: String,
        now: Instant = SAMPLE_TIME,
        start: Start = Start(),
    ): View {
        val parent = FrameLayout(context)
        val widget = WeatherWidget.draw(context, width, now, start).apply(context, parent)
        parent.addView(widget)
        val density = context.resources.displayMetrics.density
        parent.measure(exactly(width * density), exactly(height * density))
        parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
        parent.saveScreenshot(screenshot)
        return widget
    }

    private fun View.assertNothingClipped(case: String) {
        for (view in shownTextViews()) {
            val room = view.parent as View
            assertTrue("${view.text} fits in $case", view.right <= room.width && view.bottom <= room.height)
            assertEquals("${view.text} is whole in $case", 0, view.layout.getEllipsisCount(0))
            assertTrue(
                "${view.text} is whole in $case",
                view.layout.getLineWidth(0) <= view.width && view.layout.height <= view.height,
            )
        }
    }

    /** That the texts of neighboring days or hours keep [gap] pixels apart. */
    private fun View.assertApart(
        line: Int,
        text: Int,
        gap: Float,
    ) {
        val columns = findViewById<ViewGroup>(line)
        val ends =
            (0 until columns.childCount).map { index ->
                val column = columns.getChildAt(index)
                val view = column.findViewById<TextView>(text)
                val start = column.left + view.left + view.layout.getLineLeft(0)
                Triple(view.text, start, start + view.layout.getLineWidth(0))
            }
        assertTrue("a line of several", ends.size > 1)
        ends.zipWithNext { (name, _, end), (next, start) ->
            assertTrue("$name and $next are ${start - end} apart", start - end >= gap)
        }
    }

    private fun exactly(pixels: Float) = View.MeasureSpec.makeMeasureSpec(pixels.toInt(), View.MeasureSpec.EXACTLY)

    private fun View.shownTextViews() = descendants().filterIsInstance<TextView>().filter { it.isShownIn(this) }

    private fun View.shownTexts() = shownTextViews().map { it.text.toString() }

    /** [View.isShown] needs a window, which a widget drawn here has none of. */
    private fun View.isShownIn(root: View): Boolean =
        visibility == View.VISIBLE && (this === root || (parent as View).isShownIn(root))
}
