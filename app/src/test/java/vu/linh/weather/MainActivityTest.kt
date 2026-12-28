package vu.linh.weather

import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.AlertDialog
import android.app.Application
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.View.MeasureSpec.EXACTLY
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class MainActivityTest {
    private val opened = mutableListOf<ActivityController<MainActivity>>()

    /** Its answers would come from the internet, at any time, also during another test. */
    private fun offlineActivity(): ActivityController<MainActivity> =
        Robolectric.buildActivity(MainActivity::class.java).also {
            it.get().get = { url -> throw IOException("$url is out of reach in tests") }
            opened += it
        }

    /** What still runs in the background would otherwise show its result during another test, which breaks that. */
    @After
    fun closeScreens() = opened.filterNot { it.get().isDestroyed }.forEach { it.destroy() }

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight-xhdpi")
    fun `light screen fits`() = checkScreen("app-light")

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `dark screen fits`() = checkScreen("app-dark")

    @Test
    @Config(qualifiers = "w320dp-h640dp-notnight-xhdpi", fontScale = 1.5f)
    fun `fits with large texts`() = checkScreen("app-large")

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight-xhdpi")
    fun `the widget stays while the settings scroll`() = checkWidgetStays("app-scrolled-light")

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `the widget stays in the dark`() = checkWidgetStays("app-scrolled-dark")

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-night-xhdpi")
    fun `the widget leaves room for the settings on a phone held sideways`() = checkWidgetStays("app-sideways")

    private fun checkWidgetStays(screenshot: String) {
        val application = RuntimeEnvironment.getApplication()
        val store = WeatherStore(application)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
        store.hoursShown = 12
        val activity = offlineActivity().setup().get()
        val screen = activity.window.decorView
        val preview = activity.findViewById<View>(R.id.preview)
        val settings = activity.findViewById<ScrollView>(R.id.settings)
        val place = preview.placeOn(screen)
        assertTrue("room for the settings", settings.height > screen.height * 0.4)

        val frosted = activity.findViewById<View>(R.id.is_frosted)
        frosted.requestRectangleOnScreen(Rect(0, 0, frosted.width, frosted.height), true)
        assertTrue("scrolled", settings.scrollY > 0)
        frosted.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(place, preview.placeOn(screen))
        assertEquals("shows the change", View.VISIBLE, preview.findViewById<View>(R.id.frosting).visibility)
        screen.saveScreenshot(screenshot)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `the release notes say what an update changes`() {
        val application = RuntimeEnvironment.getApplication()
        val soFar = openReleaseNotes("release-notes-so-far-dark")
        assertTrue("Keep offering an update that the phone did not install" in soFar)

        downloadUpdate(application)
        assertEquals("Nothing that you would notice.", openReleaseNotes("release-notes-nothing-dark"))

        downloadUpdate(
            application,
            "Show how strong the wind blows in each of the next hours (#1002)",
            "Let the widget show the tides (#1001)",
        )
        assertEquals(
            "• Show how strong the wind blows in each of the next hours\n• Let the widget show the tides",
            openReleaseNotes("release-notes-dark"),
        )
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight-xhdpi")
    fun `the release notes look right in light`() {
        downloadUpdate(RuntimeEnvironment.getApplication(), "Let the widget show the tides (#1001)")
        openReleaseNotes("release-notes-light")
    }

    private fun openReleaseNotes(screenshot: String): String {
        val activity = offlineActivity().setup().get()
        val link = activity.findViewById<View>(R.id.release_notes)
        link.requestRectangleOnScreen(Rect(0, 0, link.width, link.height), true)
        activity.window.decorView.saveScreenshot("$screenshot-link")
        link.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog()
        dialog.window!!.decorView.saveScreenshot(screenshot)
        return dialog.findViewById<TextView>(android.R.id.message).text.toString()
    }

    private fun downloadUpdate(
        application: Application,
        vararg changes: String,
    ) {
        val installed = application.packageManager.getPackageInfo(application.packageName, 0).longVersionCode
        val update = File(application.cacheDir, "update.apk").apply { writeText("an update") }
        val build = PackageInfo()
        build.packageName = application.packageName
        build.longVersionCode = installed + 1
        build.versionName = "1.144"
        shadowOf(application.packageManager).setPackageArchiveInfo(update.path, build)
        Updater(application, { versionJson(application, build.longVersionCode, changes.toList()) }).check()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `says why an update was not installed, and offers it again`() {
        val application = RuntimeEnvironment.getApplication()
        downloadUpdate(application, "Show the wind (#1002)")

        val activity = offlineActivity().setup().get()
        val status = activity.findViewById<TextView>(R.id.update_status)
        assertEquals(View.GONE, status.visibility)
        Updater(application).install()
        androidAnswers(application, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, "INSTALL_FAILED_USER_RESTRICTED")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, status.visibility)
        assertTrue("INSTALL_FAILED_USER_RESTRICTED" in status.text)
        assertEquals("Install version 1.144", activity.findViewById<Button>(R.id.update).text)
        status.requestRectangleOnScreen(Rect(0, 0, status.width, status.height), true)
        activity.window.decorView.saveScreenshot("app-update-failed")

        val reopened = offlineActivity().setup().get().findViewById<TextView>(R.id.update_status)
        assertTrue("INSTALL_FAILED_USER_RESTRICTED" in reopened.text)

        Updater(application).install()
        androidAnswers(application, PackageInstaller.STATUS_FAILURE_INVALID, "INSTALL_PARSE_FAILED_NOT_APK")
        shadowOf(Looper.getMainLooper()).idle()
        val button = activity.findViewById<Button>(R.id.update)
        assertTrue("no longer there to install", "Check for updates" in button.text)
        Updater(application).forgetFailure()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.GONE, reopened.visibility)
    }

    @Test
    fun `remembers the chosen days and refresh interval`() {
        val activity = offlineActivity().setup().get()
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
    @Config(qualifiers = "w360dp-h1700dp-night-xhdpi")
    fun `changes how the widget looks`() {
        val application = RuntimeEnvironment.getApplication()
        WeatherStore(application).saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
        val activity = offlineActivity().setup().get()
        val store = WeatherStore(activity)
        activity.findViewById<Spinner>(R.id.widget_theme).setSelection(1)
        shadowOf(Looper.getMainLooper()).idle()
        activity.findViewById<ViewGroup>(R.id.background_colors).getChildAt(BackgroundColor.BLUE.ordinal).performClick()
        assertEquals(WidgetLook(WidgetTheme.LIGHT, BackgroundColor.BLUE), store.look)
        activity.findViewById<View>(R.id.is_frosted).performClick()
        assertEquals(WidgetLook(WidgetTheme.LIGHT, BackgroundColor.BLUE, isFrosted = true), store.look)
        shadowOf(Looper.getMainLooper()).idle()
        activity.window.decorView.saveScreenshot("app-look")

        assertNull("nothing to see behind a solid widget", activity.findViewById<View>(R.id.preview).background)
        activity.findViewById<SeekBar>(R.id.transparency).progress = 14
        assertEquals(70, store.look.transparency)
        assertNotNull(activity.findViewById<View>(R.id.preview).background)
        val label = activity.findViewById<TextView>(R.id.transparency_label)
        assertEquals("Transparency: 70%", label.text.toString())
        shadowOf(Looper.getMainLooper()).idle()
        activity.window.decorView.saveScreenshot("app-transparent")
        assertEquals(WidgetTheme.entries.size, activity.resources.getStringArray(R.array.theme_choices).size)

        activity.findViewById<Spinner>(R.id.sky_background).setSelection(2)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(SkyBackground.MOVING, store.look.sky)
        val colors = activity.findViewById<View>(R.id.background_color_group)
        assertEquals("the weather replaces the color", View.GONE, colors.visibility)
        activity.window.decorView.saveScreenshot("app-sky")
        assertEquals(SkyBackground.entries.size, activity.resources.getStringArray(R.array.sky_choices).size)
    }

    private fun checkIconPacks(name: String) {
        val application = RuntimeEnvironment.getApplication()
        WeatherStore(application).saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
        val activity = offlineActivity().setup().get()
        val store = WeatherStore(activity)
        val packs = activity.findViewById<Spinner>(R.id.icon_pack)
        assertEquals("Classic", packs.selectedItem)
        packs.setSelection(IconPack.WATERCOLOR.ordinal)
        shadowOf(Looper.getMainLooper()).idle()
        activity.findViewById<View>(R.id.moving_icons).performClick()
        assertEquals(WidgetLook(icons = IconPack.WATERCOLOR, movesIcons = true), store.look)
        shadowOf(Looper.getMainLooper()).idle()
        activity.window.decorView.saveScreenshot("app-icons-$name")

        // What the open list shows, which has a window of its own.
        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        for (pack in IconPack.entries) list.addView(packs.adapter.getDropDownView(pack.ordinal, null, list))
        list.setBackgroundColor(activity.getColor(R.color.card))
        val width = View.MeasureSpec.makeMeasureSpec(activity.window.decorView.width, View.MeasureSpec.EXACTLY)
        list.measure(width, View.MeasureSpec.UNSPECIFIED)
        list.layout(0, 0, list.measuredWidth, list.measuredHeight)
        list.saveScreenshot("app-icon-list-$name")
    }

    @Test
    @Config(qualifiers = "w360dp-h1700dp-xhdpi")
    fun `offers the icon packs with samples, and remembers the chosen one`() = checkIconPacks("light")

    @Test
    @Config(qualifiers = "w360dp-h1700dp-night-xhdpi")
    fun `offers the icon packs in the dark`() = checkIconPacks("dark")

    @Test
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    fun `asks for notifications until they are allowed`() {
        val activity = offlineActivity().setup().get()
        val group = activity.findViewById<View>(R.id.allow_notifications_group)
        val notifications = shadowOf(activity.getSystemService(NotificationManager::class.java))
        notifications.setNotificationsEnabled(false)
        activity.findViewById<View>(R.id.allow_notifications).performClick()
        val request = shadowOf(activity).lastRequestedPermission
        assertEquals(listOf(POST_NOTIFICATIONS), request.requestedPermissions.toList())
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(-1))
        assertEquals(View.VISIBLE, group.visibility)
        shadowOf(Looper.getMainLooper()).idle()
        activity.window.decorView.saveScreenshot("app-allow-notifications")
        val opened = shadowOf(activity).nextStartedActivity
        assertEquals("refused for good", Settings.ACTION_APP_NOTIFICATION_SETTINGS, opened.action)
        shadowOf(activity).clearNextStartedActivities()
        notifications.setNotificationsEnabled(true)
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(0))
        assertEquals(View.GONE, group.visibility)
        assertNull(shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun `offers the numbers that each setting can have, and remembers the chosen one`() {
        val activity = offlineActivity().setup().get()
        val store = WeatherStore(activity)

        fun choose(
            id: Int,
            number: String,
        ): List<String> {
            val spinner = activity.findViewById<Spinner>(id)
            val numbers = List(spinner.count) { spinner.getItemAtPosition(it).toString() }
            spinner.setSelection(numbers.indexOf(number))
            shadowOf(Looper.getMainLooper()).idle()
            return listOf(numbers.first(), numbers.last())
        }
        assertEquals("4", activity.findViewById<Spinner>(R.id.days_per_line).selectedItem)
        assertEquals(listOf("1", "14"), choose(R.id.days_shown, "9"))
        assertEquals(listOf("1", "7"), choose(R.id.days_per_line, "5"))
        assertEquals(listOf("0", "48"), choose(R.id.hours_shown, "12"))
        assertEquals(listOf("1", "12"), choose(R.id.hours_per_line, "8"))
        assertEquals(listOf("1", "24"), choose(R.id.hour_step, "3"))
        val chosen = listOf(store.daysShown, store.daysPerLine, store.hoursShown, store.hoursPerLine, store.hourStep)
        assertEquals(listOf(9, 5, 12, 8, 3), chosen)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `turns a circle on the refresh button until the weather is there`() {
        WeatherStore(RuntimeEnvironment.getApplication()).pickCity(NEW_YORK)
        val screen = offlineActivity().create()
        val activity = screen.get()
        val answers = LinkedBlockingQueue<Boolean>()
        activity.getWeather = answers::take
        // Opening the screen refreshes too.
        screen.start().resume().visible()
        val button = activity.findViewById<View>(R.id.refresh_now)
        val circle = activity.findViewById<ProgressBar>(R.id.refreshing)
        // Android draws the real one with an animation, which stays empty here.
        circle.indeterminateDrawable =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(6, Color.CYAN)
            }
        for ((answer, message) in listOf(
            true to "This is the latest weather.",
            false to "Could not get the weather. Check your connection.",
        )) {
            assertTrue(circle.isShown)
            assertFalse(button.isEnabled)
            answers.add(true)
            waitUntil { !circle.isShown }
            assertTrue(button.isEnabled)

            button.performClick()
            assertTrue(circle.isShown)
            shadowOf(Looper.getMainLooper()).idle()
            val inButton = Rect().also(circle::getGlobalVisibleRect)
            assertFalse(inButton.isEmpty)
            assertTrue(Rect().also(button::getGlobalVisibleRect).contains(inButton))
            button.requestRectangleOnScreen(Rect(0, 0, button.width, button.height * 2), true)
            circle.indeterminateDrawable.setBounds(0, 0, circle.width, circle.height)
            activity.window.decorView.saveScreenshot("app-refreshing")
            answers.add(answer)
            waitUntil { !circle.isShown }
            assertEquals(message, activity.findViewById<TextView>(R.id.refresh_status).text)
            button.performClick()
        }
        answers.add(true)
        waitUntil { !circle.isShown }

        activity.findViewById<Switch>(R.id.feels_like).performClick()
        answers.add(false)
        waitUntil { !circle.isShown }
        val status = activity.findViewById<TextView>(R.id.status)
        assertEquals("Could not get the weather. Check your connection.", status.text)
        button.performClick()
        assertEquals("the old problem is gone", "", status.text)
        answers.add(true)
    }

    @Test
    fun `doesn't get the weather again while it still does`() {
        WeatherStore(RuntimeEnvironment.getApplication()).pickCity(NEW_YORK)
        val screen = offlineActivity().create()
        val asked = AtomicInteger()
        val answers = LinkedBlockingQueue<Boolean>()
        screen.get().getWeather = {
            asked.incrementAndGet()
            answers.take()
        }
        val status = screen.get().findViewById<TextView>(R.id.status)
        screen.start().resume().visible()
        assertEquals("Getting the weather…", status.text)
        repeat(3) { screen.pause().resume() }
        answers.add(true)
        waitUntil { !status.isShown }
        assertFalse("none is waiting", screen.get().findViewById<View>(R.id.refreshing).isShown)
        assertEquals(1, asked.get())
        screen.pause().resume()
        assertTrue("again once it is done", status.isShown)
        answers.add(true)
        waitUntil { !status.isShown }
        assertEquals(2, asked.get())
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `looks for the phone after the weather is there, and only once at a time`() {
        val application = RuntimeEnvironment.getApplication()
        val store = WeatherStore(application)
        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now() - Duration.ofHours(1)))
        val screen = offlineActivity().create()
        val activity = screen.get()
        val answers = LinkedBlockingQueue<Boolean>()
        val searches = AtomicInteger()
        activity.getWeather = {
            store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
            true
        }
        activity.findPhone = {
            searches.incrementAndGet()
            answers.take()
        }
        screen.start().resume().visible()
        val status = activity.findViewById<TextView>(R.id.status)
        val circle = activity.findViewById<View>(R.id.refreshing)
        waitUntil { status.text == "Checking where the phone is…" }
        assertFalse("the weather is there", circle.isShown)
        activity.window.decorView.saveScreenshot("app-finding-phone")
        activity.findViewById<View>(R.id.refresh_now).performClick()
        waitUntil { !circle.isShown }
        assertEquals("This is the latest weather.", activity.findViewById<TextView>(R.id.refresh_status).text)
        answers.add(true)
        waitUntil { status.text.isEmpty() }
        assertEquals(1, searches.get())
    }

    @Test
    fun `looks for the phone when opened even though the background got new weather, but only after the interval`() {
        val store = WeatherStore(RuntimeEnvironment.getApplication())
        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
        store.askedPhoneAt = Instant.now() - Duration.ofHours(2)
        val screen = offlineActivity().create()
        val searches = AtomicInteger()
        val answers = LinkedBlockingQueue<Boolean>()
        screen.get().getWeather = { throw AssertionError("the weather is new") }
        screen.get().findPhone = {
            searches.incrementAndGet()
            answers.take()
        }
        screen.start().resume().visible()
        val status = screen.get().findViewById<TextView>(R.id.status)
        assertEquals("Checking where the phone is…", status.text)
        answers.add(true)
        waitUntil { status.text.isEmpty() }
        screen.pause().resume()
        assertEquals("", status.text)
        assertEquals(1, searches.get())
    }

    @Test
    fun `drops an old problem once new weather came in the background`() {
        val store = WeatherStore(RuntimeEnvironment.getApplication())
        store.pickCity(NEW_YORK)
        val screen = offlineActivity().create()
        screen.get().getWeather = { false }
        screen.start().resume().visible()
        val status = screen.get().findViewById<TextView>(R.id.status)
        waitUntil { status.text == "Could not get the weather. Check your connection." }
        screen.pause()
        store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
        screen.resume()
        assertEquals("", status.text)
    }

    @Test
    fun `refreshes when opened only after the chosen interval`() {
        val application = RuntimeEnvironment.getApplication()
        val store = WeatherStore(application)
        store.pickCity(NEW_YORK)

        fun isRefreshingAfter(age: Duration): Boolean {
            store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now() - age))
            val screen = offlineActivity().create()
            val answers = LinkedBlockingQueue<Boolean>()
            screen.get().getWeather = answers::take
            screen.start().resume().visible()
            val isRefreshing = screen.get().findViewById<View>(R.id.refreshing).isShown
            answers.add(true)
            return isRefreshing
        }
        assertFalse(isRefreshingAfter(Duration.ofMinutes(50)))
        assertTrue(isRefreshingAfter(Duration.ofMinutes(61)))
        store.refreshEvery = Duration.ofHours(4)
        assertFalse(isRefreshingAfter(Duration.ofMinutes(61)))
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `the arrows turn the widget on the screen too`() {
        val activity = offlineActivity().setup().get()
        WeatherStore(activity).daysShown = 7
        WeatherStore(activity).saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
        activity.findViewById<Spinner>(R.id.hours_shown).setSelection(6)
        shadowOf(Looper.getMainLooper()).idle()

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
        val activity = offlineActivity().setup().get()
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
        assertEquals(NEW_YORK, WeatherStore(activity).home?.place)
        val button = activity.findViewById<TextView>(R.id.home_button)
        assertEquals("Home: 20 W 34th St, New York, NY 10001, USA", button.text)
        shadowOf(Looper.getMainLooper()).idle()
        activity.window.decorView.saveScreenshot("app-home-address")
    }

    @Test
    fun `calls a home that an older version saved by its city`() {
        val application = RuntimeEnvironment.getApplication()
        WeatherStore(application).home = City(NEW_YORK, "20 W 34th St, New York, NY 10001, USA")
        application
            .getSharedPreferences("weather", Context.MODE_PRIVATE)
            .edit()
            .remove("home_address")
            .apply()
        val activity = offlineActivity().setup().get()
        assertEquals("Home: New York, NY", activity.findViewById<TextView>(R.id.home_button).text)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `finds a street address in the search box, and shows the weather right there`() {
        val activity = offlineActivity().setup().get()
        activity.getWeather = { true }
        activity.get = { "{}" }
        activity.addressSearch = {
            listOf(City(Place("New York, NY", 40.7484, -73.9857), "20 W 34th St, New York, NY 10001, USA"))
        }
        val search = activity.findViewById<EditText>(R.id.search)
        search.setText("20 W 34th St, New York")
        search.onEditorAction(EditorInfo.IME_ACTION_SEARCH)
        waitUntil { ShadowDialog.getLatestDialog() != null }
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        dialog.window!!.decorView.saveScreenshot("search-results")
        val found = dialog.listView
        assertEquals("20 W 34th St, New York, NY 10001, USA", found.adapter.getItem(0))
        shadowOf(found).performItemClick(0)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Place("New York, NY", 40.7484, -73.9857), WeatherStore(activity).place)
    }

    @Test
    fun `says in a dialog that an address was not found, where the weather's progress can't overwrite it`() {
        val activity = offlineActivity().setup().get()
        activity.addressSearch = { emptyList() }
        typeHome(activity, "Nowhere")
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        waitUntil { ShadowDialog.getLatestDialog() !== dialog }
        val message = ShadowDialog.getLatestDialog().findViewById<TextView>(android.R.id.message)
        assertEquals("No city or address found.", message.text.toString())
    }

    @Test
    fun `removes the home address`() {
        val activity = offlineActivity().setup().get()
        WeatherStore(activity).home = City(NEW_YORK, NEW_YORK.name)
        activity.findViewById<View>(R.id.home_button).performClick()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(WeatherStore(activity).home)
        assertEquals("Set home address", activity.findViewById<TextView>(R.id.home_button).text)
    }

    @Test
    fun `remembers what the timeline shows, which is everything at first`() {
        val activity = offlineActivity().setup().get()
        for (id in listOf(R.id.temperature_line, R.id.sun_times)) {
            val switch = activity.findViewById<Switch>(id)
            assertTrue(switch.isChecked)
            switch.performClick()
        }
        assertFalse(WeatherStore(activity).showsTemperatureLine)
        assertFalse(WeatherStore(activity).showsSunTimes)
    }

    @Test
    fun `remembers the units, and offers a refresh only once there is a place`() {
        val activity = offlineActivity().setup().get()
        val units = activity.findViewById<Spinner>(R.id.units)
        assertEquals("Metric", units.selectedItem)
        units.setSelection(1)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Imperial", units.selectedItem)
        assertEquals(TemperatureUnit.FAHRENHEIT, WeatherStore(activity).temperatureUnit)
        assertEquals("31 mph", WeatherStore(activity).temperatureUnit.speedText(activity, 50.0))
        assertEquals(
            TemperatureUnit.entries.size,
            activity.resources.getStringArray(R.array.unit_choices).size,
        )
        assertFalse(activity.findViewById<View>(R.id.refresh_now).isEnabled)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `the items of a list have room at their sides`() {
        val activity = offlineActivity().setup().get()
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

    private fun View.placeOn(screen: View) =
        Rect(0, 0, width, height).also { (screen as ViewGroup).offsetDescendantRectToMyCoords(this, it) }

    private fun checkScreen(screenshot: String) {
        val application = RuntimeEnvironment.getApplication()
        // A forecast without a chosen place: the screen shows it and doesn't go online for a new one.
        WeatherStore(application).saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
        shadowOf(AppWidgetManager.getInstance(application)).setRequestPinAppWidgetSupported(true)
        val activity = offlineActivity().setup().get()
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
        // Some phones' own buttons touch each other.
        val buttons = shown.filter { it.javaClass == Button::class.java }.map { it.placeOn(screen) }.sortedBy(Rect::top)
        for ((upper, lower) in buttons.zipWithNext()) assertTrue("room between buttons", lower.top > upper.bottom)
    }
}
