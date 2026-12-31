package vu.linh.weather

import android.app.Activity
import android.app.AlarmManager
import android.app.job.JobScheduler
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Looper
import android.os.Parcel
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.Settings
import android.text.Spanned
import android.text.style.TextAppearanceSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import android.widget.TextClock
import android.widget.TextView
import org.json.JSONObject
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
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowViewGroup
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import kotlin.math.abs

/** Of a text's shadow to the text on a wallpaper of the same color, the worst there is. The smallest texts have the lowest. */
private const val MIN_SHADOW_CONTRAST = 2.5f

private val BOSTON = Place("Boston, MA", 42.36, -71.06)

/** Lets Android's own code run, which chooses by a widget's size. Robolectric's stand-in for it doesn't. */
@Implements(AppWidgetHostView::class)
class RealWidgetHostView : ShadowViewGroup()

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
                listOf("Wed", "32°25°", "Thu", "31°26°", "Fri", "27°24°"),
            draw(400f, 118f, "widget").shownTexts(),
        )
    }

    @Test
    fun `shows Fahrenheit when chosen, from the exact temperature`() {
        store.temperatureUnit = TemperatureUnit.FAHRENHEIT
        store.hoursShown = 6
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val texts = draw(400f, 182f, "widget-fahrenheit").shownTexts()
        // 24.6 °C is 76 °F, while the 25 °C it rounds to is 77 °F. So are 26.4 °C and 26 °C, 80 and 79 °F.
        assertEquals("76°", texts[1])
        assertTrue(texts.toString(), "80°" in texts)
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
    fun `shows what is seen now beside what the days will be like, and at night the night first`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME, Condition.CLEAR))
        assertEquals(listOf("Clear", "Cloudy", "Partly cloudy", "Rain"), draw(400f, 118f, "widget-observed").icons())
        val night = draw(400f, 118f, "widget-night", SAMPLE_TIME.plus(Duration.ofHours(16)))
        assertEquals(listOf("Night", "Thu", "Fri"), night.textsIn(R.id.time))
    }

    @Test
    fun `shows the current temperature large`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        for ((width, height, size) in listOf(
            Triple(250f, 100f, 33f),
            Triple(384f, 118f, 41f),
            Triple(400f, 200f, 60f),
        )) {
            val text = draw(width, height, "widget-large-${width.toInt()}").findViewById<TextView>(R.id.temperature)
            val dp = text.textSize / context.resources.displayMetrics.density
            assertTrue("$dp dp at $width x $height", dp >= size)
        }
    }

    @Test
    fun `shows the current temperature right beside its icon, however wide the widget`() {
        val json = JSONObject(sample("forecast.json"))
        for (temperature in listOf(-12, 5, 25, 104)) {
            json.getJSONObject("current").put("temperature_2m", temperature)
            store.saveForecast(FetchedForecast(NEW_YORK.name, json.toString(), SAMPLE_TIME))
            for ((width, height) in listOf(250 to 100, 384 to 118, 600 to 118, 840 to 100, 400 to 200)) {
                val name = "widget-beside-$temperature-${width}x$height"
                val widget = draw(width.toFloat(), height.toFloat(), name)
                val dp = widget.resources.displayMetrics.density
                val icon = widget.placeOf(widget.findViewById(R.id.icon))
                val text = widget.findViewById<TextView>(R.id.temperature)
                assertEquals("$temperature°", text.text.toString())
                val start = widget.placeOf(text).left + text.layout.getLineLeft(0)
                widget.assertNothingClipped(name)
                assertEquals("$name begins at the side", 18 * dp, icon.left.toFloat(), 1f)
                // The 6dp between them, and what the icon or the text may leave free of its place.
                assertEquals("$name is beside its icon", 8 * dp, start - icon.right, 3 * dp)
            }
        }
    }

    private fun View.icons() =
        descendants()
            .filterIsInstance<ImageView>()
            .filter { it.isShownIn(this) }
            .map { it.parent as View }
            .distinct()
            .mapNotNull { it.contentDescription }

    /** The arrows shown, and what the widget shows first after a tap on one. */
    private fun arrowsOf(start: Start = Start()): Map<Int, Start> {
        val arrows = mutableMapOf<Int, Start>()
        WeatherWidget.draw(context, SAMPLE_TIME, start) { arrow, next -> arrows[arrow] = next }
        return arrows
    }

    /** Without the gaps between them. */
    private fun ViewGroup.columns() =
        (0 until childCount).map(::getChildAt).filter {
            it.findViewById<View>(R.id.time) !=
                null
        }

    private fun View.columnsIn(line: Int) = findViewById<ViewGroup>(line).columns().size

    @Test
    fun `keeps the days on one line, with arrows when they don't all fit`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        // Days wanted, the widget's size, and the days shown at once.
        val cases =
            listOf(
                Triple(1, 384 to 100, 1),
                Triple(4, 384 to 100, 4),
                Triple(7, 384 to 100, 4),
                Triple(14, 600 to 200, 4),
                Triple(4, 220 to 100, 4),
            )
        for ((days, size, shown) in cases) {
            store.daysShown = days
            val (width, height) = size
            val widget = draw(width.toFloat(), height.toFloat(), "widget-$days-days")
            assertEquals("$days days", shown, widget.columnsIn(R.id.days))
            assertEquals("$days days", shown < days, R.id.later_days in arrowsOf())
            widget.assertNothingClipped("$days days")
        }
    }

    @Test
    fun `the arrows lead to the first and last day, are hidden there, and leave the hours where they are`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.daysShown = 10
        store.hoursShown = 24

        fun dayAfter(
            arrow: Int,
            day: Int,
        ) = arrowsOf(Start(day, 6))[arrow]
        // Four at a time, and the last four to fill the line.
        assertEquals(listOf(4, 6, null), listOf(0, 4, 6).map { dayAfter(R.id.later_days, it)?.day })
        assertEquals(listOf(2, 0, null), listOf(6, 2, 0).map { dayAfter(R.id.earlier_days, it)?.day })
        assertEquals(6, dayAfter(R.id.later_days, 0)?.hour)

        // 24 hours, a sunset and a sunrise, of which a line shows six.
        val end = draw(384f, 182f, "widget-at-the-end", start = Start(day = 6, hour = 20))
        for ((arrow, isShown) in mapOf(
            R.id.earlier_days to true,
            R.id.later_days to false,
            R.id.earlier_hours to true,
            R.id.later_hours to false,
        )) {
            assertEquals(isShown, end.findViewById<View>(arrow).isShownIn(end))
        }
    }

    @Test
    fun `the arrows are easy to hit`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.daysShown = 10
        store.hoursShown = 24
        val turned = draw(384f, 182f, "widget-turned", start = Start(day = 3, hour = 6))
        for (arrow in listOf(R.id.earlier_days, R.id.later_days, R.id.earlier_hours, R.id.later_hours)) {
            val view = turned.findViewById<View>(arrow)
            val least = 48 * turned.resources.displayMetrics.density
            assertTrue(
                "${view.contentDescription}: ${view.width}x${view.height}",
                minOf(view.width, view.height) >= least,
            )
        }
        assertEquals("Sat", turned.findViewById<ViewGroup>(R.id.days).shownTexts().first())
        turned.assertNothingClipped("turned")
    }

    @Test
    fun `an arrow on the home screen turns the widget`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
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
    fun `shows every day without knowing its size`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val texts = WeatherWidget.draw(context, SAMPLE_TIME).apply(context, FrameLayout(context)).shownTexts()
        assertEquals(listOf("New York, NY", "25°", "Wed", "32°25°", "Thu", "31°26°", "Fri", "27°24°"), texts)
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
        assertEquals(listOf("12 PM", "3 PM", "4:33 PM", "6 PM", "9 PM"), line.textsIn(R.id.time))
    }

    private fun View.textsIn(id: Int) = shownTextViews().filter { it.id == id }.map { it.text.toString() }

    @Test
    fun `names the day of the first hour in view, and of each one that starts another day`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.hoursShown = 24
        store.hourStep = 3

        fun daysAt(hour: Int) =
            draw(384f, 200f, "widget-hours-from-$hour", start = Start(hour = hour))
                .findViewById<View>(R.id.hours)
                .textsIn(R.id.day)
        // 12, 3, 4:33, 6 and 9 PM, then midnight.
        assertEquals(listOf("Wed", "", "", "", "", "Thu"), daysAt(0))
        assertEquals(listOf("Thu", "", "", "", "", ""), daysAt(7))
        assertEquals(listOf("Thu", "", "", "Fri", "", ""), daysAt(12))
    }

    private fun View.middleOf(id: Int): Float {
        val view = findViewById<View>(id)
        val place = Rect(0, 0, view.width, view.height)
        (this as ViewGroup).offsetDescendantRectToMyCoords(view, place)
        return place.exactCenterY()
    }

    @Test
    fun `shows sunset between the hours, and the temperatures on a curve`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.hoursShown = 24
        store.showsChanceOfRain = true
        for (look in listOf(WidgetLook(), WidgetLook(WidgetTheme.LIGHT))) {
            store.look = look
            val widget = draw(384f, 220f, "widget-timeline-${look.theme.name.lowercase()}", start = Start(hour = 4))
            widget.assertNothingClipped("timeline")
            val columns = widget.findViewById<ViewGroup>(R.id.hours).columns()
            assertEquals(
                listOf("2 PM", "3 PM", "4 PM", "4:33 PM", "5 PM", "6 PM"),
                columns.map { it.findViewById<TextView>(R.id.time).text.toString() },
            )
            assertEquals("Sunset", columns[3].findViewById<TextView>(R.id.chance).text.toString())
            val hours = columns.filterIndexed { index, _ -> index != 3 }

            fun degreesOf(column: View) =
                column
                    .findViewById<TextView>(R.id.temperatures)
                    .text
                    .toString()
                    .removeSuffix("°")
                    .toInt()

            widget.assertLineThroughDotsOf(hours)
            for ((one, other) in hours.zipWithNext()) {
                val rise = one.middleOf(R.id.dot) - other.middleOf(R.id.dot)
                assertEquals(degreesOf(other).compareTo(degreesOf(one)), rise.compareTo(0f))
            }
        }
    }

    /** That the line passes through the middle of the dot in each of [hours]. */
    private fun View.assertLineThroughDotsOf(hours: List<View>) {
        val line = findViewById<ImageView>(R.id.curve)
        val picture = (line.drawable as BitmapDrawable).bitmap
        for (column in hours) {
            val x = (column.left + column.width / 2) * picture.width / line.width
            val drawn = (0 until picture.height).filter { Color.alpha(picture.getPixel(x, it)) > 128 }
            val y = line.top + (drawn.average() + 0.5) * line.height / picture.height
            assertEquals("${column.textsIn(R.id.temperatures)}", column.middleOf(R.id.dot).toDouble(), y, 3.0)
        }
    }

    @Test
    fun `colors the line by the weather of each hour`() {
        store.hoursShown = 12
        store.showsSunTimes = false
        val json = JSONObject(sample("forecast.json"))
        val hourly = json.getJSONObject("hourly")
        // The code and the chance of rain or snow, from the second hour on, the first one shown.
        val forecast =
            listOf(
                Triple(0, 0, Condition.CLEAR),
                Triple(2, 0, Condition.PARTLY_CLOUDY),
                Triple(3, 0, Condition.CLOUDY),
                Triple(45, 0, Condition.FOG),
                Triple(61, 40, Condition.LIGHT_RAIN),
                Triple(63, 90, Condition.RAIN),
                Triple(95, 90, Condition.THUNDERSTORM),
                Triple(71, 90, Condition.SNOW),
                Triple(0, 60, Condition.POSSIBLE_RAIN),
                Triple(0, 0, Condition.CLEAR),
                Triple(0, 0, Condition.CLEAR),
                Triple(63, 90, Condition.RAIN),
            )
        // The code of an hour's end tells of its rain. So the dry hour after a wet one has only its clouds.
        for ((index, hour) in forecast.withIndex().sortedBy { it.value.third.isWet }) {
            val (code, chance, condition) = hour
            val isWet = condition.isWet
            hourly.getJSONArray("weather_code").put(if (isWet) 2 + index else 1 + index, code)
            hourly.getJSONArray("cloud_cover").put(1 + index, if (code == 0) 0 else 50)
            hourly.getJSONArray("precipitation").put(2 + index, if (isWet) 1.0 else 0.0)
            hourly.getJSONArray("precipitation_probability").put(2 + index, chance)
        }
        store.saveForecast(FetchedForecast(NEW_YORK.name, json.toString(), SAMPLE_TIME))
        for (theme in listOf(WidgetTheme.DARK, WidgetTheme.LIGHT)) {
            store.look = WidgetLook(theme)
            forecast.chunked(6).forEachIndexed { page, hours ->
                val name = "widget-line-colors-${theme.name.lowercase()}-$page"
                val widget = draw(384f, 220f, name, start = Start(hour = page * 6))
                val columns = widget.findViewById<ViewGroup>(R.id.hours).columns()
                val line = widget.findViewById<ImageView>(R.id.curve)
                val picture = (line.drawable as BitmapDrawable).bitmap
                for ((column, hour) in columns.zip(hours)) {
                    val (_, chance, condition) = hour
                    val x = (column.left + column.width / 2) * picture.width / line.width
                    val drawn = (0 until picture.height).map { picture.getPixel(x, it) }.filter { Color.alpha(it) > 64 }
                    val middle = drawn[drawn.size / 2]
                    val isDay = hourly.getJSONArray("is_day").getInt(1 + page * 6 + columns.indexOf(column)) == 1
                    val degrees =
                        column
                            .textsIn(R.id.temperatures)
                            .single()
                            .removeSuffix("°")
                            .toInt()
                    val color =
                        LineColor.colorOf(
                            store.lineColors,
                            condition,
                            isDay,
                            degrees,
                            TemperatureUnit.CELSIUS,
                            store.hotFrom,
                        )
                    for (part in listOf(Color::red, Color::green, Color::blue)) {
                        assertEquals("$name $condition", part(color).toFloat(), part(middle).toFloat(), 8f)
                    }
                    val strength = LineColor.strengthOf(condition, chance)
                    assertEquals("$name $condition", strength * 255, Color.alpha(middle).toFloat(), 8f)
                }
            }
        }
    }

    @Test
    fun `the color of the line is stronger the higher the chance of rain`() {
        for (condition in listOf(Condition.POSSIBLE_RAIN, Condition.RAIN, Condition.SNOW, Condition.THUNDERSTORM)) {
            val strengths = listOf(10, 30, 50, 70, 90, null).map { LineColor.strengthOf(condition, it) }
            assertEquals("$condition", strengths.sorted().distinct(), strengths)
        }
        assertEquals(1f, LineColor.strengthOf(Condition.CLEAR, 10))
    }

    @Test
    fun `a line of any color is easy to see on every background`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.hoursShown = 6
        for (color in LineColor.entries.map(LineColor::standard) + listOf(Color.BLACK, Color.RED, Color.GREEN)) {
            store.lineColors = LineColor.entries.associateWith { color }
            for (theme in listOf(WidgetTheme.DARK, WidgetTheme.LIGHT)) {
                store.look = WidgetLook(theme)
                val name = "widget-line-${Integer.toHexString(color)}-${theme.name.lowercase()}"
                val line = draw(384f, 220f, name).findViewById<ImageView>(R.id.curve)
                val picture = (line.drawable as BitmapDrawable).bitmap
                val drawn = (0 until picture.height).map { picture.getPixel(picture.width / 2, it) }
                for (background in BackgroundColor.entries) {
                    val behind = if (theme == WidgetTheme.LIGHT) background.light else background.dark
                    val contrast = drawn.filter { Color.alpha(it) > 200 }.maxOf { contrast(it, behind) }
                    assertTrue("$name on $background: $contrast", contrast >= 3)
                }
            }
        }
    }

    @Test
    fun `a sunny line gets redder with the heat, from the round number of the unit on`() {
        val colors = LineColor.entries.associateWith(LineColor::standard)
        for ((unit, degrees) in listOf(
            TemperatureUnit.CELSIUS to listOf(5, 20, 23, 26, 30, 40),
            TemperatureUnit.FAHRENHEIT to listOf(40, 70, 76, 83, 90, 110),
        )) {
            store.temperatureUnit = unit

            fun colorAt(
                degrees: Int,
                condition: Condition = Condition.CLEAR,
                isDay: Boolean = true,
            ) = LineColor.colorOf(colors, condition, isDay, degrees, unit, store.hotFrom)
            val greens = degrees.map { Color.green(colorAt(it)) }
            assertEquals(LineColor.SUNNY.standard, colorAt(degrees[1]))
            assertEquals(LineColor.HOT.standard, colorAt(degrees[4]))
            assertEquals("$unit $greens", greens.distinct().sortedDescending(), greens.distinct())
            assertEquals("$unit $greens", 4, greens.distinct().size)
            assertEquals(LineColor.CLEAR_NIGHT.standard, colorAt(degrees[5], isDay = false))
            assertEquals(LineColor.CLOUDY.standard, colorAt(degrees[5], Condition.CLOUDY))
        }
        assertEquals("each unit has its own", 90, store.hotFrom)
        store.hotFrom = 80
        store.temperatureUnit = TemperatureUnit.CELSIUS
        assertEquals(30, store.hotFrom)
        for (unit in TemperatureUnit.entries) assertTrue(unit.standardHot in unit.hotChoices)
    }

    @Test
    fun `shows a hot day on the line`() {
        val json = JSONObject(sample("forecast.json"))
        val hourly = json.getJSONObject("hourly")
        listOf(18, 21, 24, 27, 30, 34).forEachIndexed { index, degrees ->
            hourly.getJSONArray("temperature_2m").put(1 + index, degrees)
            hourly.getJSONArray("weather_code").put(1 + index, 0)
            hourly.getJSONArray("precipitation").put(2 + index, 0.0)
        }
        store.saveForecast(FetchedForecast(NEW_YORK.name, json.toString(), SAMPLE_TIME))
        store.hoursShown = 6
        store.showsSunTimes = false
        for (theme in listOf(WidgetTheme.DARK, WidgetTheme.LIGHT)) {
            store.look = WidgetLook(theme)
            draw(384f, 220f, "widget-hot-${theme.name.lowercase()}").assertNothingClipped("hot")
        }
    }

    @Test
    fun `a tap opens the settings only until the person holds the widget for them`() {
        val manager = shadowOf(AppWidgetManager.getInstance(context))
        val id = manager.createWidget(WeatherWidget::class.java, R.layout.widget)

        fun tap(view: Int): String? {
            WeatherWidget.redrawAll(context)
            manager.getViewFor(id).findViewById<View>(view).performClick()
            return shadowOf(context).nextStartedActivity?.component?.className
        }
        val settings = MainActivity::class.java.name
        store.holdsForSettings = true
        assertEquals("there is no place to show yet", settings, tap(R.id.message))
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
        store.holdsForSettings = false
        assertEquals(settings, tap(android.R.id.background))
        // On the widget that is already there.
        store.holdsForSettings = true
        assertNull(tap(android.R.id.background))
        store.showsSettingsButton = true
        assertEquals(settings, tap(R.id.open_settings))
        store.holdsForSettings = false
        assertEquals(settings, tap(android.R.id.background))
    }

    private fun View.clock(): TextClock? = findViewById<TextClock>(R.id.clock)?.takeIf { it.isShownIn(this) }

    /** Of the whole widget, and where a tap opens it. */
    private fun View.assertClockInMiddle(case: String) {
        val clock = placeOf(clock()!!)
        assertEquals(case, width / 2f, clock.exactCenterX(), width * 0.02f)
        assertTrue(case, placeOf(findViewById(R.id.open_clock_middle)).contains(clock.centerX(), clock.centerY()))
    }

    @Test
    fun `shows a clock in every style in the middle or at the top right`() {
        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        saveFavorite("Home", Place("Paris, France", 48.85, 2.35))
        store.idShownWhenAway = store.favorites.single().id
        assertNull(draw(384f, 118f, "widget-clock-off").clock())
        val density = context.resources.displayMetrics.density
        for (style in ClockStyle.entries) {
            store.clockStyle = style
            for (hours in listOf(0, 12)) {
                store.hoursShown = hours
                val case = "${style.name.lowercase()}-$hours"
                store.clockPlace = ClockPlace.MIDDLE
                val middle = draw(384f, WidgetDrawing.designHeight(context), "widget-clock-middle-$case")
                middle.assertNothingClipped(case)
                assertTrue("Home 25°" in middle.shownTexts())
                middle.assertClockInMiddle(case)

                store.clockPlace = ClockPlace.TOP_RIGHT
                val corner = draw(384f, WidgetDrawing.designHeight(context), "widget-clock-corner-$case")
                corner.assertNothingClipped(case)
                assertFalse("Home 25°" in corner.shownTexts())
                val clock = corner.placeOf(corner.clock()!!)
                assertEquals(corner.width - 18 * density, clock.right.toFloat(), 1.5f)
                assertTrue(
                    corner
                        .placeOf(
                            corner.findViewById(R.id.open_clock_corner),
                        ).contains(clock.centerX(), clock.centerY()),
                )
            }
        }
        store.showsRefreshButton = true
        store.showsSettingsButton = true
        for (place in listOf(ClockPlace.MIDDLE, ClockPlace.TOP_RIGHT)) {
            store.clockPlace = place
            val widget = draw(384f, WidgetDrawing.designHeight(context), "widget-clock-buttons-$place")
            val sign = widget.placeOf(widget.findViewById(R.id.refresh_sign))
            val name = widget.placeOf(widget.findViewById(R.id.place))
            assertEquals("the buttons stay beside the place", name.top.toFloat(), sign.top.toFloat(), 1.5f)
            assertTrue(widget.placeOf(widget.clock()!!).right <= sign.left)
        }
    }

    @Test
    fun `a tap on the only place doesn't open the clock beside it`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        for ((clockPlace, tap) in listOf(
            ClockPlace.MIDDLE to R.id.open_clock_middle,
            ClockPlace.TOP_RIGHT to R.id.open_clock_corner,
        )) {
            store.clockPlace = clockPlace
            val widget = draw(384f, 118f, "widget-clock-one-place-$clockPlace")
            val place = widget.placeOf(widget.findViewById(R.id.place))
            assertTrue("$clockPlace", widget.placeOf(widget.findViewById(tap)).left >= place.right - 1)
        }
    }

    @Test
    fun `keeps the clock in the middle beside any place, or none`() {
        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        store.clockPlace = ClockPlace.MIDDLE
        draw(384f, 118f, "widget-clock-middle-no-weather").assertClockInMiddle("no weather")
        for (name in listOf("New York, NY", "Rancho Santa Margarita, CA")) {
            store.saveForecast(FetchedForecast(name, sample("forecast.json"), SAMPLE_TIME))
            for (width in listOf(300f, 384f, 480f)) {
                val case = "$name-${width.toInt()}"
                val widget = draw(width, 118f, "widget-clock-middle-$case")
                widget.assertNothingClipped(case)
                widget.assertClockInMiddle(case)
            }
        }
        store.saveFavorite("Home", City(NEW_YORK, NEW_YORK.name))
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.hidesOnlyPlace = true
        val nameless = draw(384f, 118f, "widget-clock-middle-nameless")
        assertFalse("Home" in nameless.shownTexts())
        nameless.assertClockInMiddle("nameless")
    }

    @Test
    fun `a clock that had a line of its own goes to the middle`() {
        context
            .getSharedPreferences("weather", 0)
            .edit()
            .putString("clock_place", "OWN_LINE")
            .commit()
        assertEquals(ClockPlace.MIDDLE, store.clockPlace)
    }

    @Test
    fun `the clock has the phone's hours, the widget's look, and opens the alarms`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        SystemClock.setCurrentTimeMillis(SAMPLE_TIME.plus(Duration.ofHours(4)).toEpochMilli())
        store.clockPlace = ClockPlace.MIDDLE
        store.clockStyle = ClockStyle.PLAIN
        for ((hours, text) in listOf("12" to "6:00", "24" to "18:00")) {
            Settings.System.putString(context.contentResolver, Settings.System.TIME_12_24, hours)
            val seeThrough = WidgetLook(WidgetTheme.LIGHT, transparency = 100)
            for ((name, look) in listOf("solid" to WidgetLook(), "clear" to seeThrough)) {
                val clock = drawLook("widget-clock-$hours-$name", look).clock()!!
                assertEquals(text, clock.text.toString())
                val shadows = (clock.text as? Spanned)?.getSpans(0, text.length, TextAppearanceSpan::class.java)
                assertEquals("shadow over all of it", look.transparency > 0, !shadows.isNullOrEmpty())
                if (!shadows.isNullOrEmpty()) {
                    val spanned = clock.text as Spanned
                    assertEquals(
                        0 to text.length,
                        shadows.single().let {
                            spanned.getSpanStart(it) to
                                spanned.getSpanEnd(it)
                        },
                    )
                }
            }
        }
        for ((place, view) in listOf(
            ClockPlace.MIDDLE to R.id.open_clock_middle,
            ClockPlace.TOP_RIGHT to R.id.open_clock_corner,
        )) {
            store.clockPlace = place
            draw(384f, 220f, "widget-clock-tapped").findViewById<View>(view).performClick()
            assertEquals(AlarmClock.ACTION_SHOW_ALARMS, shadowOf(context).nextStartedActivity.action)
        }
    }

    @Test
    fun `moves the clock on the widget that is already there`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val widget = WeatherWidget.draw(context, now = SAMPLE_TIME).apply(context, FrameLayout(context))
        for ((place, box) in listOf(
            ClockPlace.MIDDLE to R.id.clock_middle_box,
            ClockPlace.TOP_RIGHT to R.id.clock_corner_box,
            ClockPlace.OFF to null,
        )) {
            store.clockPlace = place
            WeatherWidget.draw(context, now = SAMPLE_TIME).reapply(context, widget)
            assertEquals("$place", box, (widget.clock()?.parent as View?)?.id)
        }
    }

    @Test
    fun `hides the name of a favorite only while there is no other place to show`() {
        store.followPhone()
        store.savePhonePlace(BOSTON)
        store.saveForecast(FetchedForecast(BOSTON.name, sample("forecast.json"), SAMPLE_TIME))
        store.hidesOnlyPlace = true

        fun topOf(
            name: String,
            now: Instant = SAMPLE_TIME,
        ): String {
            val widget = draw(384f, 118f, "widget-only-place-$name", now)
            widget.assertNothingClipped(name)
            return widget.shownTexts().first()
        }
        assertEquals("a city isn't known without its name", "Boston, MA", topOf("city"))
        saveFavorite("Home", BOSTON)
        assertEquals("25°", topOf("home"))
        assertTrue("old weather", topOf("old", SAMPLE_TIME.plus(Duration.ofHours(4))).startsWith("Home · "))

        store.showsSettingsButton = true
        val widget = draw(384f, 118f, "widget-only-place-button")
        val days = widget.placeOf(widget.findViewById<ViewGroup>(R.id.days).columns().first())
        assertTrue(widget.placeOf(widget.findViewById(R.id.settings_sign)).bottom <= days.top)
        store.showsSettingsButton = false

        store.savePhonePlace(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        assertEquals("New York, NY\u00A0›", topOf("away"))
        store.savePhonePlace(BOSTON)
        assertEquals("still the weather of the last place", "New York, NY", topOf("back"))
        store.stopFollowingPhone()
        store.saveForecast(FetchedForecast(BOSTON.name, sample("forecast.json"), SAMPLE_TIME))
        assertEquals("25°", topOf("only-favorite"))
        saveFavorite("Work", NEW_YORK)
        assertEquals("Home\u00A0›", topOf("two"))
    }

    @Test
    fun `leaves out the icons of the hours only when the line has the colors of the weather`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.hoursShown = 24
        store.showsHourIcons = false
        for (showsChance in listOf(true, false)) {
            store.showsChanceOfRain = showsChance
            for (theme in listOf(WidgetTheme.DARK, WidgetTheme.LIGHT)) {
                store.look = WidgetLook(theme)
                val chance = if (showsChance) "chance" else "no-chance"
                val name = "widget-no-hour-icons-${theme.name.lowercase()}-$chance"
                val widget = draw(384f, 220f, name, start = Start(hour = 4))
                widget.assertNothingClipped(name)
                val hours = widget.findViewById<ViewGroup>(R.id.hours)
                assertEquals(emptyList<CharSequence>(), hours.icons())
                assertEquals(
                    "2 PM, Clear",
                    hours
                        .columns()
                        .first()
                        .findViewById<View>(R.id.time)
                        .contentDescription,
                )
                widget.assertLineThroughDotsOf(hours.columns().filterIndexed { index, _ -> index != 3 })
            }
        }
        store.colorsLineByWeather = false
        assertTrue(draw(384f, 220f, "widget-plain-line").findViewById<ViewGroup>(R.id.hours).icons().isNotEmpty())
    }

    @Test
    fun `shows the moon as it is that night, also behind clouds`() {
        store.hoursShown = 6

        /** December 23 has a full moon. */
        fun litAfter(days: Long): Int {
            val night = SAMPLE_TIME.plus(Duration.ofDays(days))
            val json = JSONObject(sampleFrom(LocalDate.of(2026, 12, 23).plusDays(days)))
            json.getJSONObject("current").put("is_day", 0).put("weather_code", 0)
            json.getJSONObject("daily").apply { listOf("sunrise", "sunset").forEach(::remove) }
            val hourly = json.getJSONObject("hourly")
            for (hour in 0 until hourly.getJSONArray("time").length()) {
                hourly.getJSONArray("is_day").put(hour, 0)
                hourly.getJSONArray("weather_code").put(hour, if (hour % 2 == 0) 0 else 2)
            }
            store.saveForecast(FetchedForecast(NEW_YORK.name, json.toString(), night))
            for (theme in listOf(WidgetTheme.LIGHT, WidgetTheme.DARK)) {
                store.look = WidgetLook(theme)
                draw(384f, 220f, "widget-moon-$days-${theme.name.lowercase()}", night)
            }
            return litPixels(draw(384f, 220f, "widget-moon-$days", night).findViewById(R.id.icon))
        }
        val lit = listOf(0L, 4L, 8L, 12L, 16L).map(::litAfter)
        assertEquals("$lit", lit.sortedDescending(), lit)
        assertEquals("$lit", lit.size, lit.distinct().size)
        assertTrue("$lit", litAfter(24) > lit.last())
    }

    @Test
    fun `shows possible rain and snow in front of the sun or moon`() {
        store.hoursShown = 6
        store.showsChanceOfRain = true
        val json = JSONObject(sample("forecast.json"))
        val hourly = json.getJSONObject("hourly")
        for (hour in 0 until hourly.getJSONArray("time").length()) {
            // The time of what falls is that of the hour's end.
            hourly.getJSONArray("weather_code").put(hour, if (hour % 6 == 0) 61 else 0)
            hourly.getJSONArray("cloud_cover").put(hour, 0)
            hourly.getJSONArray("precipitation").put(hour, if (hour % 6 == 0) 1.0 else 0.0)
            hourly.getJSONArray("precipitation_probability").put(hour, if (hour % 6 == 1) 20 else 60)
            hourly.getJSONArray("temperature_2m").put(hour, if (hour % 6 == 3) 0.0 else 9.0)
        }
        store.saveForecast(FetchedForecast(NEW_YORK.name, json.toString(), SAMPLE_TIME))
        val expected =
            listOf("Rain possible", "Rain possible", "Snow possible", "Rain possible", "Light rain", "Clear")
        for ((name, now) in mapOf("day" to SAMPLE_TIME, "night" to SAMPLE_TIME.plus(Duration.ofHours(12)))) {
            for (theme in listOf(WidgetTheme.LIGHT, WidgetTheme.DARK)) {
                store.look = WidgetLook(theme)
                val widget = draw(384f, 220f, "widget-possible-rain-$name-${theme.name.lowercase()}", now)
                val hours = widget.findViewById<ViewGroup>(R.id.hours).icons()
                assertEquals(name, expected, hours.filter { it != "Sunset" })
            }
        }
    }

    @Test
    fun `shows the sun or moon, not light rain, beside a low chance of rain`() {
        store.hoursShown = 6
        store.hourStep = 2
        store.showsChanceOfRain = true
        val json = JSONObject(sample("forecast.json"))
        val hourly = json.getJSONObject("hourly")
        for (hour in 0 until hourly.getJSONArray("time").length()) {
            hourly.getJSONArray("weather_code").put(hour, 51)
            hourly.getJSONArray("precipitation").put(hour, 0.1)
            hourly.getJSONArray("precipitation_probability").put(hour, 4)
            hourly.getJSONArray("cloud_cover").put(hour, if (hour % 4 == 0) 10 else 27)
        }
        store.saveForecast(FetchedForecast(NEW_YORK.name, json.toString(), SAMPLE_TIME))
        val icons = draw(384f, 220f, "widget-unlikely-rain").icons()
        assertTrue("$icons", "Clear" in icons && "Partly cloudy" in icons)
        assertFalse("$icons", "Light rain" in icons)
    }

    private fun litPixels(icon: View): Int {
        val picture = icon.descendants().first() as ImageView
        val moon = (picture.drawable as BitmapDrawable).bitmap
        return (0 until moon.width).sumOf { x ->
            (0 until moon.height).count { Color.alpha(moon.getPixel(x, it)) > 200 }
        }
    }

    @Test
    fun `shows the line and the sun only when chosen`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.hoursShown = 24
        for (showsChance in listOf(true, false)) {
            store.showsChanceOfRain = showsChance

            fun drawn(name: String) =
                draw(384f, 220f, "widget-$name-${if (showsChance) "chance" else "no-chance"}", start = Start(hour = 4))
                    .also { it.assertNothingClipped(name) }

            /** How many different ones there are. */
            fun View.temperatureHeights() =
                findViewById<ViewGroup>(R.id.hours)
                    .columns()
                    .filter { it.textsIn(R.id.temperatures) != listOf("") }
                    .map { it.middleOf(R.id.temperatures) }
                    .distinct()
                    .size
            store.showsTemperatureLine = false
            store.showsSunTimes = true
            val withoutLine = drawn("no-line")
            assertFalse(withoutLine.findViewById<View>(R.id.curve).isShownIn(withoutLine))
            assertFalse(withoutLine.descendants().any { it.id == R.id.dot && it.isShownIn(withoutLine) })
            assertEquals(1, withoutLine.temperatureHeights())
            assertTrue("4:33 PM" in withoutLine.textsIn(R.id.time))

            store.showsSunTimes = false
            assertEquals(
                listOf("2 PM", "3 PM", "4 PM", "5 PM", "6 PM", "7 PM"),
                drawn("no-line-no-sun").textsIn(R.id.time).takeLast(6),
            )
            store.showsTemperatureLine = true
            val withLine = drawn("no-sun")
            assertTrue(withLine.findViewById<View>(R.id.curve).isShownIn(withLine))
            assertTrue(withLine.temperatureHeights() > 1)

            // The launcher keeps the view it has, and only applies what is new.
            store.showsTemperatureLine = false
            WeatherWidget.draw(context, SAMPLE_TIME).reapply(context, withLine)
            assertFalse(withLine.findViewById<View>(R.id.curve).isShownIn(withLine))
        }
    }

    @Test
    fun `leaves the sun out where it doesn't rise, and with hours far apart`() {
        store.hoursShown = 12
        store.hoursPerLine = 12
        store.hourStep = 8

        fun hasSun() = draw(384f, 220f, "widget-sunless").textsIn(R.id.chance).any { "Sun" in it }
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        assertFalse(hasSun())
        store.hourStep = 1
        assertTrue(hasSun())
        val sunless = JSONObject(sample("forecast.json"))
        sunless.getJSONObject("daily").apply { listOf("sunrise", "sunset").forEach(::remove) }
        store.saveForecast(FetchedForecast(NEW_YORK.name, sunless.toString(), SAMPLE_TIME))
        assertFalse(hasSun())
    }

    @Test
    fun `shows the chance of rain, and what the temperature feels like`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.daysShown = 7
        store.hoursShown = 24
        store.showsChanceOfRain = true
        store.showsFeelsLike = true
        val widget = draw(384f, 200f, "widget-everything")
        widget.assertNothingClipped("everything")
        assertEquals("28°", widget.textsIn(R.id.temperature).single())
        assertEquals("34°27°", widget.textsIn(R.id.temperatures).first())
        assertEquals("all but the hour with 0%", 4 + 5, widget.textsIn(R.id.chance).count { it.endsWith("%") })
        assertTrue(widget.textsIn(R.id.chance).last().startsWith("☂"))
        draw(384f, 200f, "widget-everything-turned", start = Start(day = 2, hour = 10)).assertNothingClipped("turned")
        draw(340f, 200f, "widget-everything-340", start = Start(day = 2, hour = 10)).assertNothingClipped("narrow")
        // A forecast from before the update has neither.
        val json =
            sample(
                "forecast.json",
            ).replace("apparent_temperature", "a").replace("precipitation_probability", "p")
        store.saveForecast(FetchedForecast(NEW_YORK.name, json, SAMPLE_TIME))
        val old = draw(384f, 200f, "widget-everything-old")
        assertEquals("25°", old.textsIn(R.id.temperature).single())
        assertTrue(old.textsIn(R.id.chance).all(String::isEmpty))
    }

    @Test
    fun `says nothing of rain at a chance of 0%`() {
        store.hoursShown = 6
        store.showsChanceOfRain = true
        val json = JSONObject(sample("forecast.json"))
        val chances = json.getJSONObject("hourly").getJSONArray("precipitation_probability")
        for (hour in 0 until chances.length()) chances.put(hour, if (hour < 24 && hour % 2 == 0) 40 else 0)
        store.saveForecast(FetchedForecast(NEW_YORK.name, json.toString(), SAMPLE_TIME))
        val texts = draw(384f, 220f, "widget-no-rain").textsIn(R.id.chance)
        assertTrue("$texts", texts.any { it.endsWith("40%") })
        assertTrue("$texts", texts.any(String::isEmpty))
        assertTrue("$texts", texts.none { it.endsWith(" 0%") || it == "0%" })
    }

    @Test
    fun `says below the current weather what is unusual about it, but no more than two things`() {
        val json = JSONObject(sample("forecast.json"))
        val hourly = json.getJSONObject("hourly")

        fun highlightsWith(
            felt: Double,
            gusts: Double,
            uv: Double,
        ): String? {
            hourly.getJSONArray("apparent_temperature").put(0, felt)
            hourly.getJSONArray("wind_gusts_10m").put(1, gusts)
            hourly.getJSONArray("uv_index").put(0, uv)
            store.saveForecast(FetchedForecast(NEW_YORK.name, json.toString(), SAMPLE_TIME))
            val name = "widget-highlights-${felt.toInt()}-${gusts.toInt()}-${uv.toInt()}"
            for (height in listOf(50f, 100f)) draw(250f, height, "$name-$height").assertNothingClipped(name)
            val widget = draw(384f, 118f, name)
            val line = widget.textsIn(R.id.highlights).singleOrNull() ?: return null
            val current = widget.placeOf(widget.findViewById(R.id.current))
            if ("·" in line) {
                val start = widget.findViewById<TextView>(R.id.highlights).layout.getLineLeft(0)
                assertEquals("$line is longer, and begins with the current weather", 0f, start, 1f)
                val place = widget.placeOf(widget.findViewById(R.id.highlights))
                assertEquals(current.left, place.left)
                assertTrue("$line has room beyond the current weather", place.right > current.right)
            } else {
                val center = widget.centerOf(R.id.highlights)
                assertEquals("$line is centered below the current weather", current.exactCenterX(), center, 1f)
            }
            return line
        }
        assertEquals(null, highlightsWith(felt = 26.0, gusts = 30.0, uv = 5.4))
        assertEquals("Feels like 31°", highlightsWith(felt = 31.0, gusts = 49.0, uv = 5.4))
        assertEquals("Feels like 20°", highlightsWith(felt = 20.0, gusts = 49.0, uv = 5.4))
        assertEquals("Gusts 64 km/h · UV 11", highlightsWith(felt = 24.6, gusts = 64.4, uv = 10.6))
        store.temperatureUnit = TemperatureUnit.FAHRENHEIT
        assertEquals("Gusts 40 mph · Feels like 101°", highlightsWith(felt = 38.6, gusts = 64.4, uv = 10.6))
        store.showsFeelsLike = true
        assertEquals("Gusts 40 mph · UV 11", highlightsWith(felt = 38.6, gusts = 64.4, uv = 10.6))
        store.hoursShown = 6
        store.showsChanceOfRain = true
        store.look = WidgetLook(WidgetTheme.LIGHT)
        draw(384f, 200f, "widget-highlights-everything").assertNothingClipped("everything")
    }

    @Test
    fun `shows the worst warning of the next 24 hours in place of what is unusual`() {
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))

        fun warning(
            event: String,
            severity: Severity,
            inHours: Long,
            hours: Long = 6,
        ) = SAMPLE_TIME.plus(Duration.ofHours(inHours)).let {
            Warning(event, severity, it, it.plus(Duration.ofHours(hours)), text = "")
        }

        fun lineWith(
            name: String,
            vararg warnings: Warning,
        ): String? {
            store.saveWarnings(NEW_YORK, warnings.toList())
            for (height in listOf(
                50f,
                100f,
            )) {
                draw(250f, height, "widget-warning-$name-$height").assertNothingClipped(name)
            }
            return draw(384f, 118f, "widget-warning-$name").textsIn(R.id.highlights).singleOrNull()
        }
        val flood = warning("Flood Watch", Severity.MODERATE, inHours = -1)
        val storm = warning("Severe Thunderstorm Warning", Severity.SEVERE, inHours = 23)
        assertEquals("⚠ Flood Watch until 2 PM", lineWith("one", flood))
        assertEquals("one that has not started", "⚠ Severe Thunderstorm Warning +1", lineWith("two", flood, storm))
        val longName = warning("Severe Thunderstorm Warning", Severity.SEVERE, inHours = -1)
        assertEquals("too long with its end", "⚠ Severe Thunderstorm Warning", lineWith("long", longName))
        val wind = warning("High Wind", Severity.SEVERE, inHours = -1, hours = 30)
        assertEquals("⚠ High Wind until 2 PM tomorrow +1", lineWith("tomorrow", flood, wind))
        val heat = warning("Onda de Calor", Severity.SEVERE, inHours = -1)
        assertEquals("⚠ Heat wave until 2 PM", lineWith("translated", heat))
        store.look = WidgetLook(WidgetTheme.LIGHT)
        lineWith("light", flood)
        assertEquals(null, lineWith("later", warning("Heat Advisory", Severity.EXTREME, inHours = 25)))
        store.saveWarnings(NEW_YORK, listOf(flood, storm))
        store.daysShown = 7
        store.hoursShown = 12
        store.showsChanceOfRain = true
        val widget = draw(384f, 177f, "widget-warning-everything")
        widget.assertNothingClipped("everything")
        val line = widget.placeOf(widget.findViewById(R.id.highlights))
        val days = widget.placeOf(widget.findViewById(R.id.days))
        assertTrue("${line.right} is left of the days at ${days.left}", line.right <= days.left + 1)
    }

    @Test
    fun `a tap on the warning is like one anywhere else on the widget`() {
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.saveWarnings(
            NEW_YORK,
            listOf(Warning("Flood Watch", Severity.SEVERE, SAMPLE_TIME, SAMPLE_TIME.plus(Duration.ofHours(6)), "")),
        )
        val line = draw(384f, 118f, "widget-warning-tapped").findViewById<View>(R.id.highlights)
        val tappable = generateSequence(line) { it.parent as? View }.filter(View::hasOnClickListeners)
        assertEquals(emptyList<View>(), tappable.toList())
    }

    @Test
    fun `a tap on a day opens that day`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val widget = draw(384f, 118f, "widget-tapped")
        widget.findViewById<ViewGroup>(R.id.days).columns()[1].performClick()
        val opened = shadowOf(context).nextStartedActivity
        assertEquals(DayActivity::class.java.name, opened.component?.className)
        assertEquals("day:2026-12-24", opened.dataString)
    }

    @Test
    fun `a tap in the middle of a day opens it beside the arrows, too`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.daysShown = 14
        for ((width, perLine) in listOf(384 to 4, 384 to 5, 340 to 4, 384 to 3)) {
            store.daysPerLine = perLine
            val widget = draw(width.toFloat(), 118f, "widget-days-to-tap-$perLine-$width", start = Start(day = 3))
            for (arrow in listOf(R.id.earlier_days, R.id.later_days)) {
                widget.findViewById<View>(arrow).setOnClickListener {}
            }
            // Android delivers taps only in a window.
            val size = FrameLayout.LayoutParams(widget.width, widget.height)
            Robolectric
                .buildActivity(Activity::class.java)
                .setup()
                .get()
                .setContentView(widget.parent as View, size)
            shadowOf(Looper.getMainLooper()).idle()
            for ((index, column) in widget.findViewById<ViewGroup>(R.id.days).columns().withIndex()) {
                widget.tapMiddleOf(column)
                val opened = shadowOf(context).nextStartedActivity
                assertEquals("day $index of $perLine at $width", "day:2026-12-${26 + index}", opened?.dataString)
            }
        }
    }

    private fun View.tapMiddleOf(view: View) {
        val place = Rect(0, 0, view.width, view.height)
        (this as ViewGroup).offsetDescendantRectToMyCoords(view, place)
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            dispatchTouchEvent(MotionEvent.obtain(0, 0, action, place.exactCenterX(), place.exactCenterY(), 0))
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `puts as many days and hours on a line as the person chooses`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.daysShown = 14
        store.hoursShown = 48
        store.showsChanceOfRain = true
        for ((days, hours) in listOf(1 to 1, 2 to 3, 5 to 8, 7 to 12)) {
            store.daysPerLine = days
            store.hoursPerLine = hours
            val widget = draw(384f, 200f, "widget-line-of-$days-$hours", start = Start(day = 3, hour = 9))
            assertEquals(days, widget.columnsIn(R.id.days))
            assertEquals(hours, widget.columnsIn(R.id.hours))
            widget.assertNothingClipped("$days days and $hours hours on a line")
        }
    }

    @Test
    fun `lines up at both sides, with everything centered in its column`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        for ((days, hours) in listOf(3 to 6, 4 to 24, 2 to 4)) {
            store.daysShown = days
            store.hoursShown = hours
            val widget = draw(384f, 200f, "widget-sides-$days-$hours")
            val dp = widget.resources.displayMetrics.density

            fun View.leftInWidget(): Float = if (this === widget) 0f else left + (parent as View).leftInWidget()

            fun TextView.start() = leftInWidget() + layout.getLineLeft(0)

            fun TextView.end() = leftInWidget() + layout.getLineRight(0)
            val place = widget.findViewById<TextView>(R.id.place)
            assertEquals(18 * dp, place.start() + place.paddingLeft, 1f)
            val hourTimes =
                widget
                    .findViewById<ViewGroup>(
                        R.id.hours,
                    ).columns()
                    .map { it.findViewById<TextView>(R.id.time) }
            assertEquals("first of $hours hours", 18 * dp, hourTimes.first().start(), 6 * dp)
            val lastDay = widget.findViewById<ViewGroup>(R.id.days).columns().last()
            val lastTemperatures = lastDay.findViewById<TextView>(R.id.temperatures)
            assertEquals("last of $days days", widget.width - 18 * dp, lastTemperatures.end(), 6 * dp)
            for (column in widget.descendants().filter { it.id == R.id.time }.map { it.parent as ViewGroup }) {
                val texts = column.descendants().filterIsInstance<TextView>().filter { it.isShownIn(widget) }
                for (text in texts.filter { it.text.isNotEmpty() }) {
                    assertEquals(
                        "${text.text}",
                        column.width / 2f,
                        (text.start() + text.end()) / 2 - column.leftInWidget(),
                        2f,
                    )
                }
            }
        }
    }

    @Test
    fun `shows a favorite beside the place only in another state or country`() {
        store.pickCity(NEW_YORK)
        saveFavorite("Home", BOSTON, Condition.CLEAR)
        store.idShownWhenAway = store.favorites.single().id
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        assertFalse("Home 25°" in draw(384f, 100f, "widget-picked").shownTexts())

        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val away = draw(384f, 100f, "widget-away")
        assertTrue("Home 25°" in away.shownTexts())
        away.assertNothingClipped("away")
        store.idShownWhenAway = null
        assertFalse("Home 25°" in draw(384f, 100f, "widget-home-off").shownTexts())
        store.idShownWhenAway = store.favorites.single().id
        store.showNextPlace()
        assertFalse("already in view", "Home 25°" in draw(384f, 100f, "widget-shows-home").shownTexts())
        store.showNextPlace()
        store.savePhonePlace(Place("Worcester, MA", 42.26, -71.8))
        assertFalse("Home 25°" in draw(384f, 100f, "widget-near-home").shownTexts())
    }

    private fun saveFavorite(
        label: String,
        place: Place,
        sky: Condition = Condition.RAIN,
    ) {
        store.saveFavorite(label, City(place, place.name))
        val id = store.favorites.last().id
        store.saveForecast(FetchedForecast(place.name, sample("forecast.json"), SAMPLE_TIME, sky), id)
    }

    @Test
    fun `a tap on the place leads to each favorite, then back to where the phone is`() {
        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.hoursShown = 12
        val alone = draw(384f, 220f, "widget-no-favorites")
        assertEquals("New York, NY", alone.shownTexts().first())
        assertFalse(alone.findViewById<View>(R.id.next_place).isShownIn(alone))

        saveFavorite("Home", BOSTON, Condition.CLEAR)
        saveFavorite("Vacation home", Place("Miami, FL", 25.76, -80.19))
        val names =
            List(4) {
                val widget = draw(384f, 220f, "widget-place-$it")
                widget.assertNothingClipped("place $it")
                assertTrue(widget.findViewById<View>(R.id.next_place).isShownIn(widget))
                store.showNextPlace()
                widget.shownTexts().first().substringBefore("\u00A0")
            }
        assertEquals(listOf("New York, NY", "Home", "Vacation home", "New York, NY"), names)
    }

    @Test
    fun `the place is easy to hit, and leaves the current weather and the days their taps`() {
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        saveFavorite("Home", BOSTON)
        // Which makes the days higher.
        store.showsChanceOfRain = true
        for (hours in listOf(0, 12)) {
            store.hoursShown = hours
            val widget = draw(384f, WidgetDrawing.designHeight(context), "widget-place-tap-$hours")
            val density = context.resources.displayMetrics.density
            val tap = widget.placeOf(widget.findViewById(R.id.next_place))
            assertTrue("${tap.height() / density} high", tap.height() >= 36 * density)
            assertTrue(tap.contains(widget.placeOf(widget.findViewById(R.id.place)).apply { right = tap.right }))
            assertTrue(tap.bottom < widget.placeOf(widget.findViewById(R.id.icon)).top)
            val day = widget.findViewById<ViewGroup>(R.id.days).columns().first()
            assertTrue(tap.bottom <= widget.placeOf(day).top)
        }
    }

    @Test
    fun `a tap on the place switches the widget on the home screen`() {
        val manager = AppWidgetManager.getInstance(context)
        val id = shadowOf(manager).createWidget(WeatherWidget::class.java, R.layout.widget)
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
        store.saveFavorite("Home", City(BOSTON, BOSTON.name))
        val home = store.favorites.single().id
        store.saveForecast(FetchedForecast(BOSTON.name, sampleFromToday(), Instant.now()), home)
        WeatherWidget.redrawAll(context)

        fun name() =
            shadowOf(manager)
                .getViewFor(id)
                .findViewById<TextView>(R.id.place)
                .text
                .toString()
        assertEquals("New York, NY\u00A0›", name())
        shadowOf(manager).getViewFor(id).findViewById<View>(R.id.next_place).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Home\u00A0›", name())
    }

    @Test
    @Config(shadows = [RealWidgetHostView::class])
    fun `shows the hours only where the widget is high enough, also after it is resized`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
        store.hoursShown = 12
        val launcher = AppWidgetHostView(context)
        launcher.updateAppWidget(WeatherWidget.drawForLauncher(context, 1).asSentToLauncher())

        fun showsHoursAt(height: Int): Boolean {
            launcher.layOut(384f, height.toFloat())
            launcher.saveScreenshot("widget-hours-at-$height")
            launcher.assertNothingClipped("$height")
            assertEquals("the days at $height", 3, launcher.columnsIn(R.id.days))
            return launcher.findViewById<View>(R.id.hours).isShownIn(launcher)
        }
        // Up and down again, as while the person drags its edge.
        for (height in listOf(100, 145, 150, 155, 178, 213, 155, 145, 100)) {
            assertEquals("$height", height >= 150, showsHoursAt(height))
        }
    }

    @Test
    fun `calls the phone's place by the favorite it is at, and doesn't show that twice`() {
        store.followPhone()
        store.savePhonePlace(BOSTON.copy(latitude = BOSTON.latitude + 0.01))
        store.saveForecast(FetchedForecast(BOSTON.name, sample("forecast.json"), SAMPLE_TIME))
        saveFavorite("Home", BOSTON)
        saveFavorite("Work", BOSTON.copy(latitude = BOSTON.latitude + 0.03))
        assertEquals(listOf("Home", "Work"), store.places.map(WidgetPlace::name))
        assertEquals("Home\u00A0›", draw(384f, 118f, "widget-at-home").shownTexts().first())

        store.savePhonePlace(NEW_YORK)
        assertEquals(
            "the phone's weather is still that of the last place",
            "Boston, MA",
            store.shownForecast?.placeName,
        )
        assertEquals(listOf("New York, NY", "Home", "Work"), store.places.map(WidgetPlace::name))
        store.showNextPlace()
        assertEquals("Home", store.shown?.name)
        store.savePhonePlace(BOSTON)
        store.savePhonePlace(NEW_YORK)
        assertEquals("goes with the phone again once that was there", "New York, NY", store.shown?.name)
    }

    @Test
    fun `shows a favorite without weather yet, and still leads to the others`() {
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.saveFavorite("Home", City(BOSTON, BOSTON.name))
        store.showNextPlace()
        val widget = draw(384f, 118f, "widget-favorite-waiting")
        assertEquals(listOf("Home\u00A0›", "No weather yet"), widget.shownTexts())
        assertTrue(widget.findViewById<View>(R.id.next_place).isShownIn(widget))
    }

    @Test
    fun `shows the first favorite until the phone is found`() {
        store.followPhone()
        saveFavorite("Home", BOSTON)
        assertEquals("Home", store.shown?.name)
        store.savePhonePlace(NEW_YORK)
        assertEquals("New York, NY", store.shown?.name)
    }

    @Test
    fun `shows only the favorites once it no longer follows the phone, also when the first is changed or removed`() {
        store.pickCity(Place("Paris, France", 48.85, 2.35))
        store.followPhone()
        store.stopFollowingPhone()
        assertEquals("nothing is known, and Paris is over", null, store.shown)
        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.stopFollowingPhone()
        assertEquals(listOf("Choose a place"), draw(384f, 118f, "widget-not-following").shownTexts())

        store.followPhone()
        val home = City(BOSTON, BOSTON.name)
        store.saveFavorite("Home", home)
        store.saveFavorite("Vacation home", City(Place("Miami, FL", 25.76, -80.19), "Miami, FL"))
        store.stopFollowingPhone()

        fun names() = store.places.map(WidgetPlace::name)
        assertEquals(listOf("Home", "Vacation home"), names())
        store.showNextPlace()
        store.saveFavorite("My home", home, store.favorites.first().id)
        assertEquals("a new name leaves the widget where it is", "Vacation home", store.shown?.name)
        assertEquals(listOf("My home", "Vacation home"), names())
        store.removeFavorite(store.favorites.first().id)
        assertEquals(listOf("Vacation home"), names())
        store.saveFavorite("Vacation home", home, store.favorites.single().id)
        assertEquals("the place that moved doesn't stay", listOf(BOSTON), store.places.map(WidgetPlace::place))
        store.removeFavorite(store.favorites.single().id)
        assertEquals(emptyList<String>(), names())
    }

    @Test
    fun `makes a favorite of the home that an older version saved`() {
        val old = context.getSharedPreferences("weather", Context.MODE_PRIVATE)
        val home = BOSTON.toJson().toString()
        old
            .edit()
            .putString("home", home)
            .putString("home_address", "1 Beacon St")
            .putString("home_forecast", "{}")
            .commit()
        val store = WeatherStore(context)
        val favorite = store.favorites.single()
        assertEquals(Favorite(1, "Home", City(BOSTON, "1 Beacon St")), favorite)
        assertEquals("shown to who is away, as before", favorite.id, store.idShownWhenAway)
        assertEquals(emptyList<String>(), old.all.keys.filter { it.startsWith("home") })

        old
            .edit()
            .clear()
            .putString("home", home)
            .putBoolean("shows_home", false)
            .commit()
        assertEquals(
            "Boston, MA",
            WeatherStore(context)
                .favorites
                .single()
                .city.fullName,
        )
        assertEquals(null, WeatherStore(context).idShownWhenAway)
    }

    @Test
    fun `shows the refresh and settings buttons only when chosen, off everything else and easy to hit`() {
        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.saveFavorite("Home", City(Place("Paris, France", 48.85, 2.35), "Paris, France"))
        val home = store.favorites.single().id
        store.saveForecast(FetchedForecast("Paris, France", sample("forecast.json"), SAMPLE_TIME), home)
        store.idShownWhenAway = home
        val without = draw(384f, 220f, "widget-buttons-none")
        for (button in listOf(R.id.refresh, R.id.open_settings)) {
            assertFalse(without.findViewById<View>(button).isShownIn(without))
        }

        val density = context.resources.displayMetrics.density
        for ((refresh, settings) in listOf(true to false, false to true, true to true)) {
            store.showsRefreshButton = refresh
            store.showsSettingsButton = settings
            for ((width, hours) in listOf(384f to 0, 384f to 12, 300f to 12)) {
                store.hoursShown = hours
                val case = "widget-buttons-$refresh-$settings-${width.toInt()}-$hours"
                val widget = draw(width, if (hours == 0) 118f else 220f, case)
                widget.assertNothingClipped(case)
                val signs =
                    listOf(refresh to R.id.refresh_sign, settings to R.id.settings_sign)
                        .filter { (isChosen, _) -> isChosen }
                        .map { (_, sign) -> widget.placeOf(widget.findViewById(sign)) }
                assertEquals(case, widget.width - 18 * density, signs.last().right.toFloat(), 1.5f)
                val place = widget.placeOf(widget.findViewById(R.id.place))
                val beside = widget.placeOf(widget.findViewById(R.id.beside_icon))
                for (sign in signs) {
                    assertEquals(case, place.top.toFloat(), sign.top.toFloat(), 1.5f)
                    assertEquals(case, place.height().toFloat(), sign.width().toFloat(), 1.5f)
                }
                assertTrue(case, signs.first().left - beside.right >= 8 * density)
                val days = widget.placeOf(widget.findViewById<ViewGroup>(R.id.days).columns().first())
                for (button in listOf(R.id.refresh, R.id.open_settings).map { widget.findViewById<View>(it) }) {
                    if (!button.isShownIn(widget)) continue
                    assertTrue(case, widget.placeOf(button).bottom <= days.top)
                    assertTrue(case, button.width >= 36 * density && button.height >= 36 * density)
                }
            }
        }
    }

    @Test
    fun `the buttons keep to the widget's look`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.showsRefreshButton = true
        store.showsSettingsButton = true
        drawLook("widget-buttons-light", WidgetLook(WidgetTheme.LIGHT))
        val sky = drawLook("widget-buttons-sky", WidgetLook(sky = SkyBackground.STILL, transparency = 50))
        assertTrue(sky.findViewById<View>(R.id.refresh_sign).width > 0)
    }

    @Test
    fun `the refresh button gets new weather and turns meanwhile, and the settings button opens the app`() {
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
        store.showsRefreshButton = true
        store.showsSettingsButton = true
        val manager = shadowOf(AppWidgetManager.getInstance(context))
        val id = manager.createWidget(WeatherWidget::class.java, R.layout.widget)
        WeatherWidget.redrawAll(context)
        RefreshJob.stop(context)

        fun view() = manager.getViewFor(id)
        view().findViewById<View>(R.id.refresh).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val job = context.getSystemService(JobScheduler::class.java).allPendingJobs.single()
        assertTrue(job.isExpedited)
        assertNull("says at once when there is no network", job.requiredNetwork)
        assertFalse(job.isPeriodic)
        assertTrue("turns at once", view().findViewById<View>(R.id.refresh_movement) != null)
        WeatherWidget.redrawAll(context)
        assertTrue(view().findViewById<View>(R.id.refresh_movement) == null)

        view().findViewById<View>(R.id.open_settings).performClick()
        assertEquals(MainActivity::class.java.name, shadowOf(context).nextStartedActivity.component?.className)
    }

    @Test
    fun `keeps days and hours apart beside the arrows`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.daysShown = 9
        store.hoursShown = 12
        for (width in listOf(250f, 340f, 384f)) {
            val widget = draw(width, 182f, "widget-apart-${width.toInt()}", start = Start(day = 4, hour = 3))
            val gap = 3 * widget.resources.displayMetrics.density
            widget.assertApart(R.id.days, R.id.temperatures, gap)
            widget.assertApart(R.id.days, R.id.time, gap)
            widget.assertApart(R.id.hours, R.id.time, gap)
        }
    }

    private fun drawLook(
        name: String,
        look: WidgetLook,
    ): View {
        store.look = look
        return draw(384f, 200f, name)
    }

    @Test
    fun `follows the chosen theme, color and frosting`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.hoursShown = 12
        store.daysShown = 7
        store.showsChanceOfRain = true

        fun View.textColor() = findViewById<TextView>(R.id.temperature).currentTextColor
        val dark = drawLook("widget-dark", WidgetLook())
        assertEquals(Color.WHITE, dark.textColor())
        assertFalse(dark.findViewById<View>(R.id.frosting).isShownIn(dark))

        val light = drawLook("widget-light", WidgetLook(WidgetTheme.LIGHT))
        assertEquals(context.getColor(R.color.widget_text_light), light.textColor())
        light.assertNothingClipped("light")
        for (color in BackgroundColor.entries) {
            drawLook("widget-dark-${color.name.lowercase()}", WidgetLook(background = color))
            drawLook("widget-light-${color.name.lowercase()}", WidgetLook(WidgetTheme.LIGHT, color))
        }
        val glass = drawLook("widget-glass", WidgetLook(background = BackgroundColor.BLUE, isFrosted = true))
        assertTrue(glass.findViewById<View>(R.id.frosting).isShownIn(glass))
        drawLook("widget-glass-light", WidgetLook(WidgetTheme.LIGHT, isFrosted = true))
    }

    @Test
    fun `lets the wallpaper through, and at the most shows nothing of its background`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.hoursShown = 12

        // Between the top edge and the texts, where there is only background.
        fun View.background() = saveScreenshot("widget-background").let { it.getPixel(it.width / 2, it.height / 40) }
        val looks =
            mapOf(
                "dark" to WidgetLook(),
                "glass" to WidgetLook(isFrosted = true),
                "light-sky" to WidgetLook(WidgetTheme.LIGHT, isFrosted = true, sky = SkyBackground.MOVING),
            )
        for ((name, look) in looks) {
            assertEquals(name, 255, Color.alpha(drawLook("widget-solid-$name", look).background()))
            val half = drawLook("widget-half-$name", look.copy(transparency = 50))
            assertEquals(name, 127.5f, Color.alpha(half.background()).toFloat(), 1f)
            val clear = drawLook("widget-clear-$name", look.copy(transparency = 100))
            assertEquals(name, 0, clear.findViewById<ViewGroup>(R.id.sky).childCount)
            assertEquals(name, Color.TRANSPARENT, clear.background())
        }
    }

    @Test
    fun `keeps its texts and icons readable on any wallpaper`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.hoursShown = 12
        store.showsChanceOfRain = true
        for (theme in listOf(WidgetTheme.DARK, WidgetTheme.LIGHT)) {
            for (transparency in listOf(50, 100)) {
                val name = "widget-wallpaper-${theme.name.lowercase()}-$transparency"
                val widget = drawLook(name, WidgetLook(theme, transparency = transparency))
                if (transparency == 100) {
                    for (text in widget.shownTextViews().filter { it.text.isNotEmpty() }) {
                        widget.setBackgroundColor(text.currentTextColor)
                        val contrast = text.contrastTo(text.currentTextColor, widget)
                        assertTrue("$name ${text.text} $contrast on its own color", contrast > MIN_SHADOW_CONTRAST)
                    }
                }
                val fromBlackToWhite = intArrayOf(Color.BLACK, Color.RED, Color.YELLOW, Color.WHITE)
                widget.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, fromBlackToWhite)
                widget.saveScreenshot(name)
            }
        }
    }

    @Test
    @Config(qualifiers = "notnight")
    fun `is light on a phone with a light theme, when it follows the phone`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val text =
            drawLook(
                "widget-phone-light",
                WidgetLook(WidgetTheme.PHONE),
            ).findViewById<TextView>(R.id.temperature)
        assertEquals(context.getColor(R.color.widget_text_light), text.currentTextColor)
    }

    @Test
    @Config(qualifiers = "night")
    fun `is dark on a phone with a dark theme, when it follows the phone`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val text = drawLook("widget-phone-dark", WidgetLook(WidgetTheme.PHONE)).findViewById<TextView>(R.id.temperature)
        assertEquals(Color.WHITE, text.currentTextColor)
    }

    @Test
    fun `says when the current weather is from once it is old`() {
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val place = draw(400f, 118f, "widget-old", SAMPLE_TIME.plus(Duration.ofHours(4))).shownTexts().first()
        assertTrue(place, place.startsWith("New York, NY · "))
    }

    @Test
    fun `goes on with the saved forecast while no new one comes, until that ends`() {
        store.hoursShown = 3
        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        saveFavorite("Home", BOSTON)
        store.idShownWhenAway = store.favorites.single().id

        fun after(
            hours: Long,
            screenshot: String,
        ) = draw(400f, 200f, screenshot, SAMPLE_TIME.plus(Duration.ofHours(hours)))

        fun View.times() = findViewById<ViewGroup>(R.id.hours).shownTexts().filter { "AM" in it || "PM" in it }
        assertEquals(listOf("10 AM", "11 AM", "12 PM"), after(0, "widget-saved-0h").times())
        assertEquals(listOf("1 PM", "2 PM", "3 PM"), after(3, "widget-saved-3h").times())
        val nextDay = after(26, "widget-saved-26h")
        assertEquals(listOf("12 PM", "1 PM", "2 PM"), nextDay.times())
        val texts = nextDay.shownTexts()
        assertTrue("$texts", texts.first().startsWith("New York, NY · Wed "))
        assertTrue("$texts", texts.any { it.startsWith("Home ") })
        assertTrue("Thu" in texts && "Wed" !in texts)
        val weekLater = after(24 * 7, "widget-saved-week").shownTexts().first()
        assertEquals("New York, NY · Dec 23\u00A0›", weekLater)
        val tooLong = after(24 * 40, "widget-saved-too-long").shownTexts()
        assertEquals(listOf("New York, NY\u00A0›", "No weather yet"), tooLong)
    }

    @Test
    fun `moves on at every full hour, for as long as there is a widget`() {
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))

        // Not the alarm for rain, which wakes the phone.
        fun hourly() = alarms.scheduledAlarms.filter { it.type == AlarmManager.RTC }
        store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now()))
        WeatherWidget.redrawAll(context)
        assertEquals("no widget", 0, alarms.scheduledAlarms.size)
        shadowOf(AppWidgetManager.getInstance(context)).createWidget(WeatherWidget::class.java, R.layout.widget)
        WeatherWidget.redrawAll(context)
        val alarm = hourly().single()
        assertEquals(0, alarm.triggerAtMs % Duration.ofHours(1).toMillis())
        assertTrue(alarm.triggerAtMs - System.currentTimeMillis() in 0..Duration.ofHours(1).toMillis())
        // The widget started them when it was added.
        RefreshJob.stop(context)
        // The alarm goes off, which sets the next one.
        alarms.scheduledAlarms.clear()
        alarm.operation!!.send()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, hourly().size)

        fun jobs() = context.getSystemService(JobScheduler::class.java).allPendingJobs.size
        assertEquals("the weather is new", 0, jobs())
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sampleFromToday(), Instant.now() - Duration.ofHours(2)))
        hourly().single().operation!!.send()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("the weather is overdue", 1, jobs())
        WeatherWidget().onDisabled(context)
        assertEquals(0, alarms.scheduledAlarms.size)
    }

    @Test
    fun `shows the forecast for this hour when new weather comes seldom`() {
        store.refreshEvery = Duration.ofHours(24)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME, Condition.CLEAR))
        val widget = draw(400f, 118f, "widget-seldom", SAMPLE_TIME.plus(Duration.ofHours(5)))
        assertEquals("New York, NY", widget.textsIn(R.id.place).single())
        assertEquals("31°", widget.textsIn(R.id.temperature).single())
        // Two of the hours left have light rain, but the average chance of all four is too low for it.
        assertEquals(listOf("Clear", "Cloudy"), widget.icons().take(2))
        val rainy = draw(400f, 118f, "widget-seldom-rain", SAMPLE_TIME.plus(Duration.ofHours(8)))
        assertEquals(listOf("Light rain", "Light rain"), rainy.icons().take(2))
    }

    @Test
    fun `asks for a place, then waits for its weather`() {
        assertEquals(listOf("Choose a place"), draw(400f, 118f, "widget-new").shownTexts())
        store.pickCity(NEW_YORK)
        assertEquals(listOf("No weather yet"), draw(400f, 118f, "widget-waiting").shownTexts())
    }

    @Test
    fun `replaces the message with the weather in the widget already shown`() {
        val widget = WeatherWidget.draw(context, now = SAMPLE_TIME).apply(context, FrameLayout(context))
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        WeatherWidget.draw(context, now = SAMPLE_TIME).reapply(context, widget)
        assertEquals(listOf("New York, NY", "25°", "Wed"), widget.shownTexts().take(3))
    }

    @Test
    fun `turns to night when the sun sets, and not with the next weather`() {
        val json = JSONObject(sample("forecast.json"))
        json.getJSONObject("current").put("weather_code", 0)
        val fetchedAt = SAMPLE_TIME.plus(Duration.ofHours(7))
        store.saveForecast(FetchedForecast(NEW_YORK.name, json.toString(), fetchedAt))
        // The sun sets at 4:33 PM.
        for ((minutes, isDay) in listOf(32L to true, 33L to false, 90L to false, 150L to false)) {
            val now = fetchedAt.plus(Duration.ofMinutes(minutes))
            assertEquals("after $minutes minutes", isDay, checkNotNull(store.shownForecast).weatherAt(now).isDay)
            draw(400f, 118f, "widget-sunset-$minutes", now)
        }
    }

    @Test
    fun `draws every condition`() {
        val codes = mapOf(0 to 0, 2 to 0, 3 to 1, 45 to 1, 61 to 1, 63 to 1, 71 to 1, 95 to 1)
        for ((code, isDay) in codes + mapOf(1 to 1, 80 to 1)) {
            val json = JSONObject(sampleBy(isDay == 1))
            json.getJSONObject("current").put("weather_code", code)
            store.saveForecast(FetchedForecast("Code $code", json.toString(), SAMPLE_TIME))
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
        val widget = WeatherWidget.draw(context, now, start).asSentToLauncher().apply(context, parent)
        parent.addView(widget)
        parent.layOut(width, height)
        parent.saveScreenshot(screenshot)
        return widget
    }

    /** In dp. */
    private fun View.layOut(
        width: Float,
        height: Float,
    ) {
        val density = context.resources.displayMetrics.density
        measure(exactly(width * density), exactly(height * density))
        layout(0, 0, measuredWidth, measuredHeight)
    }

    private fun RemoteViews.asSentToLauncher(): RemoteViews {
        val parcel = Parcel.obtain()
        writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        return RemoteViews(parcel).also { parcel.recycle() }
    }

    /** The highest contrast of anything drawn where this view is in [widget] to [color]. */
    private fun View.contrastTo(
        color: Int,
        widget: View,
    ): Float {
        val place = Rect(0, 0, width, height)
        (widget as ViewGroup).offsetDescendantRectToMyCoords(this, place)
        val pixels = IntArray(width * height)
        val picture = Bitmap.createBitmap(widget.width, widget.height, Bitmap.Config.ARGB_8888)
        widget.draw(Canvas(picture))
        picture.getPixels(pixels, 0, width, place.left, place.top, width, height)
        return pixels.maxOf { pixel ->
            val (dark, light) = listOf(Color.luminance(color), Color.luminance(pixel)).sorted()
            (light + 0.05f) / (dark + 0.05f)
        }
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

    /** Of [view] in the widget. */
    private fun View.placeOf(view: View): Rect {
        val place = Rect().also(view::getDrawingRect)
        (this as ViewGroup).offsetDescendantRectToMyCoords(view, place)
        return place
    }

    /** Of the first line of the text [id], across the widget. */
    private fun View.centerOf(id: Int): Float {
        val text = findViewById<TextView>(id)
        return placeOf(text).left + (text.layout.getLineLeft(0) + text.layout.getLineRight(0)) / 2
    }

    /** That the texts of neighboring days or hours keep [gap] pixels apart. */
    private fun View.assertApart(
        line: Int,
        text: Int,
        gap: Float,
    ) {
        val ends =
            findViewById<ViewGroup>(line).columns().map { column ->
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
