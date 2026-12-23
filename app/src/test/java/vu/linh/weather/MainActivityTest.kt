package vu.linh.weather

import android.appwidget.AppWidgetManager
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec.EXACTLY
import android.widget.ImageView
import android.widget.Spinner
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    @Test
    fun `remembers the unit, and offers a refresh only once there is a place`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.findViewById<Spinner>(R.id.temperature_unit).setSelection(1)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(TemperatureUnit.FAHRENHEIT, WeatherStore(activity).temperatureUnit)
        assertEquals(
            TemperatureUnit.entries.size,
            activity.resources.getStringArray(R.array.unit_choices).size,
        )
        assertFalse(activity.findViewById<View>(R.id.refresh_now).isEnabled)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `the items of a list have room at their sides`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val spinner = activity.findViewById<Spinner>(R.id.days_shown)
        val item = spinner.adapter.getDropDownView(3, null, spinner)
        assertEquals(24 * activity.resources.displayMetrics.density, item.paddingLeft.toFloat())
        assertEquals(item.paddingLeft, item.paddingRight)
    }

    @Test
    @Config(qualifiers = "xxhdpi")
    fun `draws the app icon`() {
        val context = RuntimeEnvironment.getApplication()
        val icon = context.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        for ((name, layers) in mapOf(
            "icon" to listOf(icon.background, icon.foreground),
            "icon-monochrome" to listOf(ColorDrawable(Color.DKGRAY), icon.monochrome),
        )) {
            val image = ImageView(context).apply { setImageDrawable(LayerDrawable(layers.toTypedArray())) }
            image.measure(EXACTLY or 324, EXACTLY or 324)
            image.layout(0, 0, 324, 324)
            image.saveScreenshot(name)
        }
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
            // Scrolls there if need be, as the person would.
            view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), true)
            assertTrue("${view.text} is on the screen", view.getGlobalVisibleRect(visible))
            assertEquals("${view.text} is not clipped", view.height, visible.height())
        }
    }
}
