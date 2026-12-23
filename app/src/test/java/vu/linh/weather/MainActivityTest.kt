package vu.linh.weather

import android.appwidget.AppWidgetManager
import android.graphics.Rect
import android.os.Looper
import android.view.View
import android.widget.Spinner
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class MainActivityTest {
    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight-xhdpi")
    fun `light screen fits`() = checkScreen("app-light")

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `dark screen fits`() = checkScreen("app-dark")

    @Test
    fun `remembers the chosen days and refresh interval`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.findViewById<Spinner>(R.id.days_shown).setSelection(6)
        activity.findViewById<Spinner>(R.id.refresh_every).setSelection(0)
        shadowOf(Looper.getMainLooper()).idle()
        val store = WeatherStore(activity)
        assertEquals(
            WeatherStore.REFRESH_CHOICES.size,
            activity.resources.getStringArray(R.array.refresh_choices).size,
        )
        assertEquals(7, store.daysShown)
        assertEquals(Duration.ofMinutes(15), store.refreshEvery)
    }

    private fun checkScreen(screenshot: String) {
        val application = RuntimeEnvironment.getApplication()
        // A forecast without a chosen place: the screen shows it and doesn't go online for a new one.
        WeatherStore(application).saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), Instant.now()))
        shadowOf(AppWidgetManager.getInstance(application)).setRequestPinAppWidgetSupported(true)
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val screen = activity.window.decorView
        screen.saveScreenshot(screenshot)

        val shown = screen.descendants().filterIsInstance<TextView>().filter(View::isShown)
        assertTrue(shown.any { it.id == R.id.search } && shown.any { it.id == R.id.use_my_location })
        for (view in shown.filter { it.text.isNotEmpty() }) {
            val visible = Rect()
            assertTrue("${view.text} is on the screen", view.getGlobalVisibleRect(visible))
            assertEquals("${view.text} is not clipped", view.height, visible.height())
        }
    }
}
