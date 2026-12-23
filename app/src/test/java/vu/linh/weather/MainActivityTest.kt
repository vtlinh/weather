package vu.linh.weather

import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec.EXACTLY
import android.view.ViewGroup
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Spinner
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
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
        activity.findViewById<EditText>(R.id.days_shown).setText("7")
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
    fun `takes a typed number, and corrects one that is out of range`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val store = WeatherStore(activity)
        val hours = activity.findViewById<EditText>(R.id.hours_shown)
        hours.requestFocus()
        hours.setText("")
        assertEquals(0, store.hoursShown)
        hours.setText("12")
        assertEquals(12, store.hoursShown)
        hours.setText("99")
        hours.clearFocus()
        assertEquals(48, store.hoursShown)
        assertEquals("48", hours.text.toString())
        activity.findViewById<EditText>(R.id.days_per_line).setText("5")
        assertEquals(5, store.daysPerLine)
        activity.findViewById<EditText>(R.id.hours_per_line).setText("8")
        assertEquals(8, store.hoursPerLine)
        activity.findViewById<EditText>(R.id.hour_step).setText("3")
        assertEquals(3, store.hourStep)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `the arrows turn the widget on the screen too`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        WeatherStore(activity).daysShown = 7
        WeatherStore(activity).saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), Instant.now()))
        activity.findViewById<EditText>(R.id.hours_shown).setText("6")

        fun firstDay() =
            activity
                .findViewById<ViewGroup>(R.id.days)
                .descendants()
                .filterIsInstance<TextView>()
                .first { it.id == R.id.time }
                .text
        val today = firstDay()
        activity.findViewById<View>(R.id.later_days).performClick()
        assertNotEquals(today, firstDay())
    }

    private fun waitUntil(isDone: () -> Boolean) {
        val deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (!isDone() && System.nanoTime() < deadline) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue(isDone())
    }

    private fun typeHome(
        activity: MainActivity,
        text: String,
    ): AutoCompleteTextView {
        activity.findViewById<View>(R.id.home_button).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val address = ShadowDialog.getLatestDialog().findViewById<AutoCompleteTextView>(R.id.address)
        address.requestFocus()
        address.setText(text)
        return address
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `suggests addresses while home is typed, and takes the chosen one`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val searched = mutableListOf<String>()
        activity.addressSearch = {
            synchronized(searched) { searched += it }
            listOf(
                City(Place("Newark, NJ", 40.7, -74.2), "20 W 34th St, Newark, NJ"),
                City(NEW_YORK, "20 W 34th St, New York, NY 10001, USA"),
            )
        }
        val address = typeHome(activity, "20 W 34th")
        waitUntil { address.adapter.count == 2 }
        // Not for what was typed on the way.
        (address.adapter as AddressSuggestions).filter.filter("20 W 3")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("20 W 34th"), searched)
        assertEquals(2, address.adapter.count)
        val dialog = ShadowDialog.getLatestDialog()
        dialog.window!!.decorView.saveScreenshot("home-dialog")
        val item = address.adapter.getView(1, null, FrameLayout(activity))
        assertFalse("Android would cut it to one line", item is TextView)
        assertEquals("20 W 34th St, New York, NY 10001, USA", item.findViewById<TextView>(android.R.id.text1).text)

        address.onItemClickListener.onItemClick(null, item, 1, 1)
        assertFalse(dialog.isShowing)
        assertEquals(NEW_YORK, WeatherStore(activity).home)
    }

    @Test
    fun `says in a dialog that an address was not found, where the weather's progress can't overwrite it`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        activity.addressSearch = { emptyList() }
        typeHome(activity, "Nowhere")
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        waitUntil { ShadowDialog.getLatestDialog() !== dialog }
        val message = ShadowDialog.getLatestDialog().findViewById<TextView>(android.R.id.message)
        assertEquals("No place with that name.", message.text.toString())
    }

    @Test
    fun `removes the home address`() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        WeatherStore(activity).home = NEW_YORK
        activity.findViewById<View>(R.id.home_button).performClick()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(WeatherStore(activity).home)
        assertEquals("Set home address", activity.findViewById<TextView>(R.id.home_button).text)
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
        val spinner = activity.findViewById<Spinner>(R.id.refresh_every)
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
