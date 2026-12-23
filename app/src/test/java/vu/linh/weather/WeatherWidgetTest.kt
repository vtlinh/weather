package vu.linh.weather

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
// The oldest Android too: a widget may only call the view methods that version allows.
@Config(qualifiers = "xxhdpi", sdk = [31, 36])
class WeatherWidgetTest {
    private val context = RuntimeEnvironment.getApplication()
    private val store = WeatherStore(context)

    @Test
    fun `shows the place, the current weather and three days`() {
        store.saveForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME)
        assertEquals(
            listOf("New York, NY", "25°") +
                listOf("Wed", "32°24°", "Thu", "31°25°", "Fri", "27°23°"),
            draw(400f, 118f, "widget").shownTexts(),
        )
    }

    @Test
    fun `fits every size without clipping`() {
        // The widest texts: two-digit frost and a long name.
        store.saveForecast("Llanfairpwllgwyngyll, United Kingdom", sample("forecast.json"), SAMPLE_TIME)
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
        store.saveForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME, Condition.CLEAR)
        assertEquals(listOf("Clear", "Clear", "Partly cloudy", "Rain"), draw(400f, 118f, "widget-observed").icons())
        val later = SAMPLE_TIME.plus(Duration.ofHours(4))
        assertEquals("Light rain", draw(400f, 118f, "widget-observed-old", later).icons()[1])
    }

    private fun View.icons() = descendants().filterIsInstance<ImageView>().map { it.contentDescription }

    @Test
    fun `wraps the days that don't fit on a line`() {
        store.saveForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME)
        // Days shown, the widget's size, and the days on each line.
        val cases =
            listOf(
                Triple(1, 384 to 100, listOf(1)),
                Triple(5, 384 to 100, listOf(5)),
                Triple(7, 384 to 100, listOf(4, 3)),
                Triple(14, 384 to 200, listOf(5, 5, 4)),
                Triple(4, 220 to 100, listOf(2, 2)),
            )
        for ((days, size, lines) in cases) {
            store.daysShown = days
            val (width, height) = size
            val widget = draw(width.toFloat(), height.toFloat(), "widget-$days-days")
            val shown = widget.findViewById<ViewGroup>(R.id.days)
            assertEquals(lines, (0 until shown.childCount).map { (shown.getChildAt(it) as ViewGroup).childCount })
            widget.assertNothingClipped("$days days")
        }
    }

    @Test
    fun `shows every day even when the launcher reports a tiny size`() {
        store.saveForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME)
        val texts = WeatherWidget.draw(context, 1f, SAMPLE_TIME).apply(context, FrameLayout(context)).shownTexts()
        assertEquals(listOf("New York, NY", "25°", "Wed", "32°24°", "Thu", "31°25°", "Fri", "27°23°"), texts)
    }

    @Test
    fun `says when the current weather is from once it is old`() {
        store.saveForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME)
        val place = draw(400f, 118f, "widget-old", SAMPLE_TIME.plus(Duration.ofHours(4))).shownTexts().first()
        assertTrue(place, place.startsWith("New York, NY · "))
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
        store.saveForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME)
        WeatherWidget.draw(context, now = SAMPLE_TIME).reapply(context, widget)
        assertEquals(listOf("New York, NY", "25°", "Wed"), widget.shownTexts().take(3))
    }

    @Test
    fun `draws every condition`() {
        val codes = mapOf(0 to 0, 2 to 0, 3 to 1, 45 to 1, 61 to 1, 63 to 1, 71 to 1, 95 to 1)
        for ((code, isDay) in codes + mapOf(1 to 1, 80 to 1)) {
            val json = sample("forecast.json").replace("\"weather_code\": 3,", "\"weather_code\": $code,")
            store.saveForecast("Code $code", json.replace("\"is_day\": 1", "\"is_day\": $isDay"), SAMPLE_TIME)
            draw(400f, 118f, "condition-$code")
        }
    }

    private fun draw(
        width: Float,
        height: Float,
        screenshot: String,
        now: Instant = SAMPLE_TIME,
    ): View {
        val parent = FrameLayout(context)
        val widget = WeatherWidget.draw(context, width, now).apply(context, parent)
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

    private fun exactly(pixels: Float) = View.MeasureSpec.makeMeasureSpec(pixels.toInt(), View.MeasureSpec.EXACTLY)

    private fun View.shownTextViews() = descendants().filterIsInstance<TextView>().filter { it.isShownIn(this) }

    private fun View.shownTexts() = shownTextViews().map { it.text.toString() }

    /** [View.isShown] needs a window, which a widget drawn here has none of. */
    private fun View.isShownIn(root: View): Boolean =
        visibility == View.VISIBLE && (this === root || (parent as View).isShownIn(root))
}
