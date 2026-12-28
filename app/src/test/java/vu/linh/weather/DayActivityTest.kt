package vu.linh.weather

import android.app.PendingIntent
import android.graphics.Bitmap
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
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
class DayActivityTest {
    private val context = RuntimeEnvironment.getApplication()
    private val store = WeatherStore(context)

    /** The window that a tap on the day at [index] opens. */
    private fun open(
        index: Int,
        now: Instant = SAMPLE_TIME,
    ): DayActivity {
        val day = checkNotNull(store.forecast).weather.daysFrom(now, 16)[index]
        val intent = shadowOf(DayActivity.open(context, day)).savedIntent
        val controller = Robolectric.buildActivity(DayActivity::class.java, intent)
        controller.get().clock = { now }
        return controller.setup().get()
    }

    private fun DayActivity.text(id: Int) = findViewById<TextView>(id).text.toString().replace('\u00A0', ' ')

    private fun DayActivity.rows(): List<List<String>> {
        val list = findViewById<ViewGroup>(R.id.hours)
        return List(list.childCount) { row ->
            list
                .getChildAt(row)
                .descendants()
                .filterIsInstance<TextView>()
                .map { it.text.toString() }
        }
    }

    private fun DayActivity.firstAndLastHour() = listOf(rows()[1], rows().last()).map { it.first() }

    private fun DayActivity.checkAndSave(name: String): Bitmap {
        val window = window.decorView
        assertTrue("${window.width}", window.width > 0)
        for (text in window.descendants().filterIsInstance<TextView>().filter { it.text.isNotEmpty() }) {
            assertTrue(
                "$name: ${text.text} is cut off",
                (0 until text.layout.lineCount).all {
                    text.layout.getEllipsisCount(it) ==
                        0
                },
            )
            if (text.maxLines == 1) assertEquals("$name: ${text.text} breaks", 1, text.layout.lineCount)
            assertTrue(
                "$name: ${text.text} is wider than its place",
                text.layout.getLineWidth(0) <= text.width - text.paddingLeft - text.paddingRight,
            )
        }
        return window.saveScreenshot(name)
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-night-xhdpi")
    fun `shows the current hour of today and the next 10, and the sun`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val today = open(0)
        assertEquals("Wednesday, December 23", today.text(R.id.title))
        assertEquals("Cloudy, 32° / 25°", today.text(R.id.summary))
        assertEquals("Sunrise 7:17 AM · Sunset 4:33 PM", today.text(R.id.sun))
        val rows = today.rows()
        assertEquals(listOf("", "", "Rain", "Gusts", "UV"), rows.first())
        assertEquals(listOf("9 AM", "25°", "15%", "18 km/h", "4"), rows[1])
        assertEquals("7 PM", rows.last().first())
        assertEquals(1 + 11, rows.size)
        today.checkAndSave("day-dark")
    }

    @Test
    @Config(qualifiers = "w320dp-h780dp-notnight-xhdpi")
    fun `shows another day from 7 AM to 9 PM`() {
        store.temperatureUnit = TemperatureUnit.FAHRENHEIT
        store.look = WidgetLook(WidgetTheme.PHONE)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val tomorrow = open(1)
        assertEquals("Thursday, December 24", tomorrow.text(R.id.title))
        assertEquals(listOf("7 AM", "9 PM"), tomorrow.firstAndLastHour())
        tomorrow.checkAndSave("day-light")
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-notnight-xhdpi", fontScale = 1.5f)
    fun `fits with large texts`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val day = open(1)
        assertEquals(1.5f, day.resources.configuration.fontScale)
        day.checkAndSave("day-large")
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-notnight-xhdpi")
    fun `looks like the widget, whatever the phone's theme`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))

        /** Of the background, left of the texts, and of the title. */
        fun colorsOf(
            name: String,
            look: WidgetLook,
        ): Pair<Int, Int> {
            store.look = look
            val day = open(1)
            val picture = day.checkAndSave(name)
            val background = picture.getPixel(picture.width / 15, picture.height / 2)
            return background to day.findViewById<TextView>(R.id.title).currentTextColor
        }
        val onDark = 0xFFE8EDF3.toInt()
        val onLight = 0xFF1B2430.toInt()
        assertEquals(Color.BLACK to onDark, colorsOf("day-plain", WidgetLook()))
        val blue = WidgetLook(background = BackgroundColor.BLUE)
        assertEquals(BackgroundColor.BLUE.dark to onDark, colorsOf("day-blue", blue))
        val glass = colorsOf("day-glass-blue", blue.copy(isFrosted = true)).first
        assertTrue("a sheen over the blue", Color.luminance(glass) > Color.luminance(BackgroundColor.BLUE.dark))
        val sky = WidgetLook(sky = SkyBackground.MOVING)
        val thursday = checkNotNull(store.forecast).weather.daysFrom(SAMPLE_TIME, 2).last()
        assertEquals("the sky of that day", thursday.sky().dark to onDark, colorsOf("day-sky", sky))
        colorsOf("day-sky-light", sky.copy(theme = WidgetTheme.LIGHT))
        colorsOf("day-glass", WidgetLook(isFrosted = true))
        colorsOf("day-glass-light", WidgetLook(WidgetTheme.LIGHT, BackgroundColor.ORANGE, isFrosted = true))
        assertEquals("as the phone", Color.WHITE to onLight, colorsOf("day-phone", WidgetLook(WidgetTheme.PHONE)))
        RuntimeEnvironment.setQualifiers("+night")
        val orange = WidgetLook(WidgetTheme.LIGHT, BackgroundColor.ORANGE)
        assertEquals(BackgroundColor.ORANGE.light to onLight, colorsOf("day-orange", orange))
        assertEquals("as the phone", Color.BLACK to onDark, colorsOf("day-phone-dark", WidgetLook(WidgetTheme.PHONE)))
    }

    @Test
    fun `its icons move when the widget's do`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        assertEquals(
            0,
            open(0)
                .window.decorView
                .movements()
                .size,
        )
        store.look = WidgetLook(movesIcons = true)
        val today = open(0)
        val rows = today.findViewById<ViewGroup>(R.id.hours)
        for (row in listOf(today.window.decorView.findViewById<View>(R.id.icon), rows.getChildAt(1))) {
            val movements = row.movements()
            assertTrue(movements.isNotEmpty())
            assertTrue(movements.all { it.isAutoStart && it.inAnimation != null })
        }
    }

    @Test
    fun `goes on past midnight, and shows the night with its sunrise`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val evening = open(0, SAMPLE_TIME.plus(Duration.ofHours(11)))
        assertEquals(listOf("8 PM", "6 AM"), evening.firstAndLastHour())
        for ((hoursLater, hours) in listOf(13L to listOf("10 PM", "8 AM"), 17L to listOf("2 AM", "12 PM"))) {
            val now = SAMPLE_TIME.plus(Duration.ofHours(hoursLater))
            val night = open(0, now)
            assertEquals("Tonight", night.text(R.id.title))
            assertEquals("Sunrise 7:17 AM", night.text(R.id.sun))
            assertEquals(hours, night.firstAndLastHour())
            assertEquals("the day after it", listOf("7 AM", "9 PM"), open(1, now).firstAndLastHour())
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-notnight-xhdpi")
    fun `shows the warnings of the day, and all of their text after a tap`() {
        checkWarnings("light")
    }

    @Test
    @Config(qualifiers = "w360dp-h780dp-night-xhdpi")
    fun `shows the warnings in the dark`() {
        checkWarnings("dark")
    }

    @Test
    fun `opens the place in view, and from a notification the one that is about`() {
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val boston = Place("Boston, MA", 42.36, -71.06)
        store.saveFavorite("Home", City(boston, boston.name))
        val home = store.favorites.single().id
        store.saveForecast(FetchedForecast(boston.name, sample("forecast.json"), SAMPLE_TIME), home)
        val end = SAMPLE_TIME.plus(Duration.ofHours(6))
        store.saveWarnings(NEW_YORK, listOf(Warning("Flood Watch", Severity.SEVERE, SAMPLE_TIME, end, "")))
        store.saveWarnings(boston, listOf(Warning("Wind Advisory", Severity.SEVERE, SAMPLE_TIME, end, "")), home)
        store.showNextPlace()

        fun PendingIntent.placeAndWarning(): List<String> {
            val controller = Robolectric.buildActivity(DayActivity::class.java, shadowOf(this).savedIntent)
            controller.get().clock = { SAMPLE_TIME }
            val activity = controller.setup().get()
            return listOf(activity.text(R.id.place), activity.text(R.id.event))
        }
        assertEquals(listOf("Home", "⚠ Wind Advisory"), DayActivity.openFirst(context).placeAndWarning())
        assertEquals(listOf("New York, NY", "⚠ Flood Watch"), DayActivity.openWarned(context).placeAndWarning())
    }

    @Test
    fun `names a foreign warning in English`() {
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val end = SAMPLE_TIME.plus(Duration.ofHours(6))
        store.saveWarnings(NEW_YORK, listOf(Warning("Onda de Calor", Severity.SEVERE, SAMPLE_TIME, end, "")))
        assertEquals("⚠ Heat wave", open(0).findViewById<TextView>(R.id.event).text)
    }

    private fun checkWarnings(theme: String) {
        store.look = WidgetLook(WidgetTheme.PHONE)
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.saveWarnings(NEW_YORK, WeatherGov.parseWarnings(sample("us_warnings.json")))

        fun DayActivity.warnings() = findViewById<ViewGroup>(R.id.warnings)

        fun DayActivity.titles() =
            warnings()
                .descendants()
                .filterIsInstance<TextView>()
                .filter { it.id != R.id.text }
                .map { "${it.text}" }
        val wind = listOf("⚠ Wind Advisory", "Until Wed 6:30 PM")
        val storm = listOf("⚠ Winter Storm Watch", "Thu 7 AM to Fri 1 AM")
        val today = open(0)
        assertEquals(storm + wind, today.titles())
        assertEquals("the day of the storm", storm, open(1).titles())
        assertEquals("after it", emptyList<String>(), open(2).titles())

        val text = today.findViewById<TextView>(R.id.text)
        assertEquals(3, text.lineCount)
        today.window.decorView.saveScreenshot("day-warnings-$theme")
        for (lines in listOf(Int.MAX_VALUE, 3)) {
            today.warnings().getChildAt(0).performClick()
            assertEquals(lines, text.maxLines)
        }
    }

    @Test
    fun `shows what an old forecast has`() {
        val json =
            sample("forecast.json")
                .replace("sunrise", "a")
                .replace("sunset", "b")
                .replace("wind_gusts_10m", "c")
                .replace("uv_index", "d")
        store.saveForecast(FetchedForecast(NEW_YORK.name, json, SAMPLE_TIME))
        val today = open(0)
        assertEquals(View.GONE, today.findViewById<View>(R.id.sun).visibility)
        assertEquals(listOf("9 AM", "25°", "15%", "", ""), today.rows()[1])
    }

    @Test
    fun `opens the app instead when there is no forecast left`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val day = open(0, SAMPLE_TIME.plus(Duration.ofDays(3)))
        assertEquals("a day without hours", emptyList<List<String>>(), day.rows())
        val controller = Robolectric.buildActivity(DayActivity::class.java)
        controller.get().clock = { SAMPLE_TIME.plus(Duration.ofDays(30)) }
        val activity = controller.create().get()
        assertTrue(activity.isFinishing)
        assertEquals(MainActivity::class.java.name, shadowOf(activity).nextStartedActivity.component?.className)
    }
}
