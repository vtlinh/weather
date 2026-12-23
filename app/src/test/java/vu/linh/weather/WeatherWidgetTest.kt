package vu.linh.weather

import android.view.View
import android.widget.FrameLayout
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
@Config(qualifiers = "xxhdpi")
class WeatherWidgetTest {
    private val context = RuntimeEnvironment.getApplication()
    private val store = WeatherStore(context)

    @Test
    fun `shows the place, the current weather and three days`() {
        store.saveForecast(LONDON.name, sample("forecast.json"), SAMPLE_TIME)
        assertEquals(
            listOf("London, United Kingdom", "25°") +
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
            for (view in widget.shownTextViews()) {
                val room = view.parent as View
                assertTrue(
                    "${view.text} fits in ${width}x$height",
                    view.right <= room.width && view.bottom <= room.height,
                )
                if (view.id != R.id.place) {
                    assertEquals("${view.text} is whole in ${width}x$height", 0, view.layout.getEllipsisCount(0))
                    assertTrue(
                        "${view.text} is whole in ${width}x$height",
                        view.layout.getLineWidth(0) <= view.width && view.layout.height <= view.height,
                    )
                }
            }
        }
    }

    @Test
    fun `says when the current weather is from once it is old`() {
        store.saveForecast(LONDON.name, sample("forecast.json"), SAMPLE_TIME)
        val place = draw(400f, 118f, "widget-old", SAMPLE_TIME.plus(Duration.ofHours(4))).shownTexts().first()
        assertTrue(place, place.startsWith("London, United Kingdom · "))
    }

    @Test
    fun `asks for a place, then waits for its weather`() {
        assertEquals(listOf("Tap to choose a place"), draw(400f, 118f, "widget-new").shownTexts())
        store.pickCity(LONDON)
        assertEquals(listOf("No weather yet. Tap to check."), draw(400f, 118f, "widget-waiting").shownTexts())
    }

    @Test
    fun `replaces the message with the weather in the widget already shown`() {
        val widget = WeatherWidget.draw(context, SAMPLE_TIME).apply(context, FrameLayout(context))
        store.saveForecast(LONDON.name, sample("forecast.json"), SAMPLE_TIME)
        WeatherWidget.draw(context, SAMPLE_TIME).reapply(context, widget)
        assertEquals(listOf("London, United Kingdom", "25°", "Wed"), widget.shownTexts().take(3))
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
        val widget = WeatherWidget.draw(context, now).apply(context, parent)
        parent.addView(widget)
        val density = context.resources.displayMetrics.density
        parent.measure(exactly(width * density), exactly(height * density))
        parent.layout(0, 0, parent.measuredWidth, parent.measuredHeight)
        parent.saveScreenshot(screenshot)
        return widget
    }

    private fun exactly(pixels: Float) = View.MeasureSpec.makeMeasureSpec(pixels.toInt(), View.MeasureSpec.EXACTLY)

    private fun View.shownTextViews() = descendants().filterIsInstance<TextView>().filter { it.isShownIn(this) }

    private fun View.shownTexts() = shownTextViews().map { it.text.toString() }

    /** [View.isShown] needs a window, which a widget drawn here has none of. */
    private fun View.isShownIn(root: View): Boolean =
        visibility == View.VISIBLE && (this === root || (parent as View).isShownIn(root))
}
