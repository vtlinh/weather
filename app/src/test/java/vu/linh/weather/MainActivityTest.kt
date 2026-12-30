package vu.linh.weather

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.Manifest.permission.POST_NOTIFICATIONS
import android.app.Activity
import android.app.AlertDialog
import android.app.Application
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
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
import org.robolectric.shadows.ShadowBuild
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

private val NEWER =
    listOf(
        Release("1.1002", listOf("See how strong the wind blows in each of the next hours", "Minor bug fixes")),
        Release("1.1001", listOf("The widget can show the tides")),
    )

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
    fun `the release notes list every version, new ones first`() {
        val soFar = openReleaseNotes("release-notes-so-far-dark")
        assertTrue(soFar, "\n\nVersion 1.51\nA notification before rain, snow or a storm starts\n" in soFar)
        assertFalse("(new)" in soFar)

        downloadUpdate(RuntimeEnvironment.getApplication())
        val notes = openReleaseNotes("release-notes-dark")
        assertTrue(notes, notes.startsWith("Version 1.1002 (new)\n${NEWER.first().notes.first()}\n"))
        assertTrue(notes.endsWith(soFar))
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-notnight-xhdpi")
    fun `the release notes look right in light`() {
        downloadUpdate(RuntimeEnvironment.getApplication())
        openReleaseNotes("release-notes-light")
    }

    @Test
    fun `a tap on the version opens the release notes, which get the newest version`() {
        val screen = offlineActivity()
        val activity = screen.get()
        val answer = AtomicReference<String>()
        activity.get = { answer.get() ?: throw IOException("offline") }
        screen.setup()
        activity.findViewById<View>(R.id.update).performClick()
        val message = ShadowDialog.getLatestDialog().findViewById<TextView>(android.R.id.message)
        assertTrue(message.text.startsWith("Version ${Updater(activity).installedVersion}\n"))

        answer.set(versionJson(activity, build = 1, NEWER))
        activity.findViewById<View>(R.id.release_notes).performClick()
        val withNewest = ShadowDialog.getLatestDialog().findViewById<TextView>(android.R.id.message)
        waitUntil { withNewest.text.startsWith("Version 1.1002 (new)\n") }
    }

    @Test
    fun `looks for an update whenever the settings open`() {
        val asked = AtomicInteger()
        for (opened in 1..2) {
            val screen = offlineActivity()
            val activity = screen.get()
            activity.get = {
                if (!it.endsWith("version.json")) throw IOException("offline")
                asked.incrementAndGet()
                versionJson(activity, build = 1, NEWER)
            }
            screen.setup()
            waitUntil { asked.get() == opened }
        }
    }

    @Test
    fun `the end of the settings leads to the website`() {
        val activity = offlineActivity().setup().get()
        val settings = activity.findViewById<ScrollView>(R.id.settings)
        settings.scrollTo(0, settings.getChildAt(0).height)
        shadowOf(Looper.getMainLooper()).idle()
        activity.window.decorView.saveScreenshot("settings-end")
        activity.findViewById<View>(R.id.website).performClick()
        assertEquals("https://weather.linh.vu", shadowOf(activity).nextStartedActivity.dataString)
    }

    @Test
    fun `a feature request is a new issue on GitHub that names the app and phone`() {
        ShadowBuild.setManufacturer("Google")
        ShadowBuild.setModel("Pixel 9")
        val activity = offlineActivity().setup().get()
        activity.findViewById<View>(R.id.feature_request).performClick()
        val issue = checkNotNull(shadowOf(activity).nextStartedActivity.data)
        assertEquals("https://github.com/vtlinh/weather/issues/new", issue.toString().substringBefore("?"))
        val phone = "Android ${Build.VERSION.RELEASE}, Google Pixel 9"
        val version = Updater(activity).installedVersion
        assertEquals("\n\n$phone, version $version", issue.getQueryParameter("body"))
    }

    private fun openReleaseNotes(screenshot: String): String {
        val activity = offlineActivity().setup().get()
        val link = activity.findViewById<View>(R.id.release_notes)
        val settings = activity.findViewById<ScrollView>(R.id.settings)
        settings.scrollTo(0, settings.getChildAt(0).height)
        shadowOf(Looper.getMainLooper()).idle()
        activity.window.decorView.saveScreenshot("$screenshot-link")
        link.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val dialog = ShadowDialog.getLatestDialog()
        dialog.window!!.decorView.saveScreenshot(screenshot)
        return dialog.findViewById<TextView>(android.R.id.message).text.toString()
    }

    private fun downloadUpdate(application: Application) {
        val installed = application.packageManager.getPackageInfo(application.packageName, 0).longVersionCode
        val update = File(application.cacheDir, "update.apk").apply { writeText("an update") }
        val build = PackageInfo()
        build.packageName = application.packageName
        build.longVersionCode = installed + 1
        build.versionName = "1.144"
        shadowOf(application.packageManager).setPackageArchiveInfo(update.path, build)
        Updater(application, { versionJson(application, build.longVersionCode, NEWER) }).check()
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `says why an update was not installed, and offers it again`() {
        val application = RuntimeEnvironment.getApplication()
        downloadUpdate(application)

        val activity = offlineActivity().setup().get()
        val status = activity.findViewById<TextView>(R.id.update_status)
        assertEquals(View.GONE, status.visibility)
        Updater(application).install()
        androidAnswers(application, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, "INSTALL_FAILED_USER_RESTRICTED")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.VISIBLE, status.visibility)
        assertTrue("INSTALL_FAILED_USER_RESTRICTED" in status.text)
        assertEquals("Update available", activity.findViewById<TextView>(R.id.update_title).text)
        val action = activity.findViewById<TextView>(R.id.update_action)
        assertEquals("Install 1.144", action.text)
        status.requestRectangleOnScreen(Rect(0, 0, status.width, status.height), true)
        activity.window.decorView.saveScreenshot("app-update-failed")

        val reopened = offlineActivity().setup().get().findViewById<TextView>(R.id.update_status)
        assertTrue("INSTALL_FAILED_USER_RESTRICTED" in reopened.text)

        Updater(application).install()
        androidAnswers(application, PackageInstaller.STATUS_FAILURE_INVALID, "INSTALL_PARSE_FAILED_NOT_APK")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("no longer there to install", View.GONE, action.visibility)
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
        val button = activity.findViewById<View>(R.id.allow_notifications)
        val notifications = shadowOf(activity.getSystemService(NotificationManager::class.java))
        notifications.setNotificationsEnabled(false)
        button.performClick()
        val request = shadowOf(activity).lastRequestedPermission
        assertEquals(listOf(POST_NOTIFICATIONS), request.requestedPermissions.toList())
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(-1))
        assertEquals(View.VISIBLE, button.visibility)
        shadowOf(Looper.getMainLooper()).idle()
        activity.window.decorView.saveScreenshot("app-allow-notifications")
        val opened = shadowOf(activity).nextStartedActivity
        assertEquals("refused for good", Settings.ACTION_APP_NOTIFICATION_SETTINGS, opened.action)
        shadowOf(activity).clearNextStartedActivities()
        notifications.setNotificationsEnabled(true)
        activity.onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(0))
        assertEquals(View.GONE, button.visibility)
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
            true to "Up to date",
            false to "Could not get the weather",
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
        assertEquals("Could not get the weather", status.text)
        button.performClick()
        assertEquals("the old problem is gone", "", status.text)
        answers.add(true)
    }

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `says that it loads the first favorite's weather when it no longer follows the phone`() {
        val application = RuntimeEnvironment.getApplication()
        val store = WeatherStore(application)
        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
        store.askedPhoneAt = Instant.now()
        val screen = offlineActivity().create()
        val activity = screen.get()
        val answers = List(2) { LinkedBlockingQueue<Boolean>() }
        val asked = AtomicInteger()
        activity.getWeather = { answers[asked.getAndIncrement()].take() }
        activity.findPhone = {}
        screen.start().resume().visible()
        activity.findViewById<View>(R.id.refresh_now).performClick()
        waitUntil { asked.get() == 1 }
        store.saveFavorite("Home", City(Place("Boston, MA", 42.36, -71.06), "Boston, MA"))
        activity.findViewById<Switch>(R.id.follows_phone).performClick()
        waitUntil { asked.get() == 2 }

        fun message() =
            activity
                .findViewById<View>(R.id.preview)
                .findViewById<TextView>(R.id.message)
                .text
                .toString()
        val status = activity.findViewById<TextView>(R.id.status)
        assertEquals("Loading weather information for Home", message())
        shadowOf(Looper.getMainLooper()).idle()
        activity.window.decorView.saveScreenshot("app-loading")
        answers[1].add(false)
        shadowOf(Looper.getMainLooper()).idle()
        // The one that the button started ends last.
        answers[0].add(false)
        waitUntil { !activity.findViewById<View>(R.id.refreshing).isShown }
        assertEquals("No weather yet", message())
        assertEquals("", status.text.toString())
        assertEquals("Could not get the weather", activity.findViewById<TextView>(R.id.refresh_status).text)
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
        waitUntil { status.text == "Finding your location…" }
        assertFalse("the weather is there", circle.isShown)
        activity.window.decorView.saveScreenshot("app-finding-phone")
        activity.findViewById<View>(R.id.refresh_now).performClick()
        waitUntil { !circle.isShown }
        assertEquals("Up to date", activity.findViewById<TextView>(R.id.refresh_status).text)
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
        assertEquals("Finding your location…", status.text)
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
        waitUntil { status.text == "Could not get the weather" }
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

    @Test
    @Config(qualifiers = "w360dp-h1100dp-xhdpi")
    fun `follows the phone only while that is on`() {
        val application = RuntimeEnvironment.getApplication()
        val store = WeatherStore(application)
        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
        store.askedPhoneAt = Instant.now()
        val boston = Place("Boston, MA", 42.36, -71.06)
        store.saveFavorite("Home", City(boston, boston.name))
        store.saveFavorite("Vacation home", City(Place("Miami, FL", 25.76, -80.19), "Miami, FL"))
        val activity = offlineActivity().create()
        activity.get().getWeather = { true }
        activity.get().findPhone = { throw AssertionError("looked for the phone") }
        activity.start().resume().visible()
        val switch = activity.get().findViewById<Switch>(R.id.follows_phone)
        assertTrue(switch.isChecked)
        activity
            .get()
            .window.decorView
            .saveScreenshot("app-follows-phone")

        // As the background does.
        val isLooking = CountDownLatch(1)
        val isStopped = CountDownLatch(1)
        thread {
            WeatherUpdater.followPhone(application, { "" }) {
                isLooking.countDown()
                try {
                    CountDownLatch(1).await()
                    null
                } finally {
                    isStopped.countDown()
                }
            }
        }
        assertTrue(isLooking.await(10, TimeUnit.SECONDS))
        switch.performClick()
        assertTrue("and GPS with it", isStopped.await(10, TimeUnit.SECONDS))
        assertFalse(store.followsPhone)
        assertEquals(listOf("Home", "Vacation home"), store.places.map(WidgetPlace::name))
        assertEquals("what notifications are about", boston, store.place)
        assertTrue(WeatherUpdater.followPhone(application, { "" }) { throw AssertionError("looked for the phone") })

        // Not allowed yet, and the person refuses.
        switch.performClick()
        val request = shadowOf(activity.get()).lastRequestedPermission
        activity.get().onRequestPermissionsResult(request.requestCode, request.requestedPermissions, intArrayOf(-1, -1))
        assertFalse(switch.isChecked)
        assertFalse(store.followsPhone)

        shadowOf(application).grantPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
        activity.get().findPhone = {}
        switch.performClick()
        assertTrue(store.followsPhone)
    }

    private fun typeFavorite(
        activity: MainActivity,
        address: String,
    ): AutoCompleteTextView {
        activity.findViewById<View>(R.id.add_favorite).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val save = (ShadowDialog.getLatestDialog() as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE)
        assertFalse("without an address", save.isEnabled)
        ShadowDialog.getLatestDialog().findViewById<EditText>(R.id.label).setText("Home")
        val field = ShadowDialog.getLatestDialog().findViewById<AutoCompleteTextView>(R.id.address)
        field.requestFocus()
        field.setText(address)
        return field
    }

    private fun press(button: Int) {
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(button).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun MainActivity.favoriteRows(): List<List<String>> =
        findViewById<ViewGroup>(R.id.favorites).let { list ->
            List(list.childCount) { row ->
                list.getChildAt(row).descendants().map { (it as TextView).text.toString() }
            }
        }

    @Test
    @Config(qualifiers = "w360dp-h640dp-night-xhdpi")
    fun `suggests addresses while a favorite's is typed, and saves the chosen one`() {
        val activity = offlineActivity().setup().get()
        val searched = mutableListOf<String>()
        activity.addressSearch = {
            synchronized(searched) { searched += it }
            listOf(
                City(Place("Newark, NJ", 40.7, -74.2), "20 W 34th St, Newark, NJ"),
                City(NEW_YORK, "20 W 34th St, New York, NY 10001, USA"),
            )
        }
        val address = typeFavorite(activity, "20 W 34th")
        waitUntil { address.adapter.count == 2 }
        // Not for what was typed on the way.
        (address.adapter as AddressSuggestions).filter.filter("20 W 3")
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf("20 W 34th"), searched)
        assertEquals(2, address.adapter.count)
        ShadowDialog
            .getLatestDialog()
            .window!!
            .decorView
            .saveScreenshot("favorite-dialog")
        val item = address.adapter.getView(1, null, FrameLayout(activity))
        assertFalse("Android would cut it to one line", item is TextView)
        assertEquals("20 W 34th St, New York, NY 10001, USA", item.findViewById<TextView>(android.R.id.text1).text)

        // As Android does before it tells of the choice.
        address.setText(address.adapter.getItem(1) as String)
        address.onItemClickListener.onItemClick(null, item, 1, 1)
        press(AlertDialog.BUTTON_POSITIVE)
        val store = WeatherStore(activity)
        assertEquals(
            NEW_YORK,
            store.favorites
                .single()
                .city.place,
        )
        assertEquals("the first one is also what notifications are about", NEW_YORK, store.place)
        assertEquals(listOf("Home"), store.places.map(WidgetPlace::name))
        assertEquals(listOf(listOf("Home", "20 W 34th St, New York, NY 10001, USA")), activity.favoriteRows())
    }

    @Test
    @Config(qualifiers = "w360dp-h1100dp-xhdpi")
    fun `lists the favorites in the light`() = checkFavorites("light")

    @Test
    @Config(qualifiers = "w360dp-h1100dp-night-xhdpi")
    fun `lists the favorites in the dark`() = checkFavorites("dark")

    private fun checkFavorites(name: String) {
        val store = WeatherStore(RuntimeEnvironment.getApplication())
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
        val places =
            mapOf(
                "Home" to City(Place("Boston, MA", 42.36, -71.06), "1 Beacon St, Boston, MA 02108, USA"),
                "Vacation home" to City(Place("Miami, FL", 25.76, -80.19), "Miami, FL"),
            )
        for ((label, city) in places) {
            store.saveFavorite(label, city)
            val forecast = FetchedForecast(city.place.name, sampleFromToday(), Instant.now(), Condition.CLEAR)
            store.saveForecast(forecast, store.favorites.last().id)
        }
        val activity = offlineActivity().setup().get()
        val screen = activity.window.decorView
        screen.saveScreenshot("app-favorites-$name")
        assertEquals(places.map { (label, city) -> listOf(label, city.fullName) }, activity.favoriteRows())

        fun shown() = activity.findViewById<TextView>(R.id.place).text.toString()
        activity.findViewById<View>(R.id.next_place).performClick()
        assertEquals("Home\u00A0›", shown())

        val away = activity.findViewById<Spinner>(R.id.shown_when_away)
        assertEquals("Nothing", away.selectedItem)
        away.setSelection(2)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(store.favorites.last().id, store.idShownWhenAway)

        activity.findViewById<ViewGroup>(R.id.favorites).getChildAt(1).performClick()
        ShadowDialog.getLatestDialog().findViewById<EditText>(R.id.label).setText("Beach")
        press(AlertDialog.BUTTON_POSITIVE)
        assertEquals(listOf("Beach", "Miami, FL"), activity.favoriteRows().last())
        assertEquals("Beach", away.selectedItem)
        assertFalse("only a new name", store.isRefreshDue())

        activity.findViewById<ViewGroup>(R.id.favorites).getChildAt(1).performClick()
        press(AlertDialog.BUTTON_NEUTRAL)
        assertEquals(1, activity.favoriteRows().size)
        assertNull(store.idShownWhenAway)
        activity.findViewById<ViewGroup>(R.id.favorites).getChildAt(0).performClick()
        press(AlertDialog.BUTTON_NEUTRAL)
        assertEquals("New York, NY", shown())
        assertEquals(View.GONE, activity.findViewById<View>(R.id.shown_when_away_row).visibility)
    }

    @Test
    fun `finds a favorite that was typed without choosing a suggestion`() {
        val activity = offlineActivity().setup().get()
        activity.get = { sample("cities.json") }
        activity.addressSearch = { emptyList() }
        typeFavorite(activity, "Somewhere")
        val dialog = ShadowDialog.getLatestDialog()
        press(AlertDialog.BUTTON_POSITIVE)
        waitUntil { ShadowDialog.getLatestDialog() !== dialog }
        shadowOf((ShadowDialog.getLatestDialog() as AlertDialog).listView).performItemClick(0)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, activity.favoriteRows().size)
        assertEquals("Home", activity.favoriteRows().single().first())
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
        activity.get = { "{}" }
        typeFavorite(activity, "Nowhere")
        val dialog = ShadowDialog.getLatestDialog() as AlertDialog
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        waitUntil { ShadowDialog.getLatestDialog() !== dialog }
        val message = ShadowDialog.getLatestDialog().findViewById<TextView>(android.R.id.message)
        assertEquals("Nothing found", message.text.toString())
    }

    @Test
    fun `the widget has its buttons only when chosen, and refreshes here, too`() {
        val store = WeatherStore(RuntimeEnvironment.getApplication())
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), Instant.now()))
        val activity = offlineActivity().setup().get()
        for ((id, button) in listOf(
            R.id.refresh_button to R.id.refresh,
            R.id.settings_button to R.id.open_settings,
        )) {
            assertFalse(activity.findViewById<View>(button).isShown)
            activity.findViewById<Switch>(id).performClick()
            assertTrue(activity.findViewById<View>(button).isShown)
        }
        assertTrue(store.showsRefreshButton && store.showsSettingsButton)

        val answers = LinkedBlockingQueue<Boolean>()
        activity.getWeather = answers::take
        activity.findViewById<View>(R.id.refresh).performClick()
        assertNotNull("turns", activity.findViewById<View>(R.id.refresh_movement))
        answers.put(true)
        waitUntil { activity.findViewById<View>(R.id.refresh_movement) == null }
    }

    @Test
    fun `remembers what the timeline shows, which is everything at first`() {
        val activity = offlineActivity().setup().get()
        // The last one first, because without the line there is no choice of its colors and of the icons.
        for (id in listOf(R.id.sun_times, R.id.hour_icons, R.id.line_colors, R.id.temperature_line)) {
            val switch = activity.findViewById<Switch>(id)
            assertTrue(switch.isShown && switch.isChecked)
            switch.performClick()
        }
        assertFalse(WeatherStore(activity).showsTemperatureLine)
        assertFalse(WeatherStore(activity).showsSunTimes)
        assertFalse(WeatherStore(activity).showsHourIcons)
        assertFalse(WeatherStore(activity).colorsLineByWeather)
        assertFalse(activity.findViewById<View>(R.id.hour_icons).isShown)
        assertFalse(activity.findViewById<View>(R.id.line_colors).isShown)
        assertFalse(activity.findViewById<View>(R.id.edit_line_colors).isShown)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun `lets the person pick the color of each kind of weather`() = checkLineColors("light")

    @Test
    @Config(qualifiers = "w360dp-h800dp-night-xhdpi")
    fun `lets the person pick the color of each kind of weather in the dark`() = checkLineColors("dark")

    private fun checkLineColors(name: String) {
        val activity = offlineActivity().setup().get()
        val store = WeatherStore(activity)
        activity.findViewById<View>(R.id.edit_line_colors).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val list = ShadowDialog.getLatestDialog() as AlertDialog
        val rows = list.findViewById<ViewGroup>(R.id.line_color_list)
        assertEquals(LineColor.entries.size, rows.childCount)
        list.saveScreenshot("app-line-colors-$name")

        fun open(kind: LineColor): AlertDialog {
            rows.getChildAt(kind.ordinal).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            return ShadowDialog.getLatestDialog() as AlertDialog
        }

        // Saved unchanged, it stays exactly the same.
        open(LineColor.HEAVY_RAIN)
        press(AlertDialog.BUTTON_POSITIVE)
        assertEquals(LineColor.entries.associateWith(LineColor::standard), store.lineColors)

        open(LineColor.HEAVY_RAIN).findViewById<ViewGroup>(R.id.ready_colors).getChildAt(0).performClick()
        press(AlertDialog.BUTTON_NEGATIVE)
        assertEquals(LineColor.HEAVY_RAIN.standard, store.lineColors[LineColor.HEAVY_RAIN])

        open(LineColor.HEAVY_RAIN).findViewById<ViewGroup>(R.id.ready_colors).getChildAt(0).performClick()
        press(AlertDialog.BUTTON_POSITIVE)
        assertEquals(LineColor.SUNNY.standard, store.lineColors[LineColor.HEAVY_RAIN])

        val picker = open(LineColor.SNOW)
        for (id in listOf(R.id.hue, R.id.saturation, R.id.brightness)) {
            val bar = picker.findViewById<SeekBar>(id)
            assertEquals("The bar has room for its colors", bar.height, bar.progressDrawable.bounds.height())
        }
        picker.saveScreenshot("app-color-picker-opened-$name")
        // White has no hue of its own, so that a slide on that bar gives it a full color.
        val hue = picker.findViewById<SeekBar>(R.id.hue)
        hue.progress = 120
        shadowOf(hue).onSeekBarChangeListener.onProgressChanged(hue, 120, true)
        picker.saveScreenshot("app-color-picker-$name")
        press(AlertDialog.BUTTON_POSITIVE)
        assertEquals(Color.GREEN, store.lineColors[LineColor.SNOW])

        list.getButton(AlertDialog.BUTTON_NEUTRAL).performClick()
        assertTrue(list.isShowing)
        assertEquals(LineColor.entries.associateWith(LineColor::standard), store.lineColors)
    }

    private fun AlertDialog.saveScreenshot(name: String) = checkNotNull(window).decorView.saveScreenshot(name)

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

    private fun Activity.choose(
        id: Int,
        position: Int,
    ) {
        findViewById<Spinner>(id).setSelection(position)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `offers round numbers for how hot is hot, in the chosen unit`() {
        val activity = offlineActivity().setup().get()
        val store = WeatherStore(activity)
        val hot = activity.findViewById<Spinner>(R.id.hot_from)
        assertEquals("30°", hot.selectedItem)
        activity.choose(R.id.units, 1)
        assertEquals("90°", hot.selectedItem)
        activity.choose(R.id.hot_from, 0)
        assertEquals(70, store.hotFrom)
        activity.choose(R.id.units, 0)
        assertEquals("30°", hot.selectedItem)
        activity.findViewById<Switch>(R.id.line_colors).performClick()
        assertFalse(hot.isShown)
    }

    @Test
    @Config(qualifiers = "w360dp-h2200dp-xhdpi")
    fun `offers a clock, a favorite without its name, and settings by holding the widget`() {
        val activity = offlineActivity().setup().get()
        val store = WeatherStore(activity)
        assertFalse(activity.findViewById<View>(R.id.clock_style).isShown)
        assertFalse("without a favorite", activity.findViewById<View>(R.id.hides_only_place).isShown)
        store.saveFavorite("Home", City(NEW_YORK, NEW_YORK.name))
        val again = offlineActivity().setup().get()
        again.findViewById<Switch>(R.id.hides_only_place).performClick()
        again.findViewById<Switch>(R.id.hold_for_settings).performClick()
        assertTrue(store.hidesOnlyPlace && store.holdsForSettings)
        assertTrue(again.findViewById<View>(R.id.shown_when_away).isShown)
        again.choose(R.id.clock_place, 2)
        assertFalse("the clock takes its place", again.findViewById<View>(R.id.shown_when_away).isShown)
        again.choose(R.id.clock_place, 1)
        assertTrue(again.findViewById<View>(R.id.shown_when_away).isShown)
        again.choose(R.id.clock_style, 5)
        assertEquals(ClockPlace.MIDDLE to ClockStyle.HANDWRITTEN, store.clockPlace to store.clockStyle)
        assertEquals(ClockPlace.entries.size, again.resources.getStringArray(R.array.clock_choices).size)
        again.window.decorView.saveScreenshot("app-new-settings")
    }

    @Test
    fun `opens from the menu of a widget, and keeps one that a launcher adds with it`() {
        val asked =
            Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 7)
        val activity =
            Robolectric
                .buildActivity(MainActivity::class.java, asked)
                .also { opened += it }
                .create()
                .get()
        assertEquals(Activity.RESULT_OK, shadowOf(activity).resultCode)
        assertEquals(7, shadowOf(activity).resultIntent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0))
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
        assertTrue(shown.any { it.id == R.id.search } && shown.any { it.id == R.id.follows_phone })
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
