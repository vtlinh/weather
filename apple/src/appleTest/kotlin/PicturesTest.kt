package vu.linh.weather

import android.graphics.Paint
import android.graphics.RectF
import android.widget.Layer
import android.widget.Layers
import kotlinx.cinterop.toKString
import platform.Foundation.NSData
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.Foundation.writeToFile
import platform.posix.getenv
import java.io.File
import java.io.toText
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal fun folder(name: String) = checkNotNull(getenv(name)).toKString()

/** When forecast.json's current weather is from: a Wednesday. */
private val SAMPLE_TIME = Instant.parse("2026-12-23T14:00:00Z")
private const val PLACE = "New York, NY"

/** Draws what the Android app's tests draw too, from the same forecast. CI uploads the pictures. */
class PicturesTest {
    private val app = WeatherApp(NSTemporaryDirectory() + NSUUID().UUIDString, folder("RESOURCES"))
    private val store = app.store
    private var time = SAMPLE_TIME.toEpochMilli() / 1000.0

    private fun seed(
        now: Instant = SAMPLE_TIME,
        condition: Condition? = null,
    ) {
        val forecast = File("${folder("SAMPLES")}/forecast.json").readText()
        store.saveForecast(FetchedForecast(PLACE, forecast, now, condition))
        time = now.toEpochMilli() / 1000.0
    }

    private fun NSData.save(name: String) {
        File(folder("PICTURES")).mkdirs()
        check(writeToFile("${folder("PICTURES")}/$name.png", atomically = true))
    }

    private fun draw(
        name: String,
        width: Double = 384.0,
        height: Double = 220.0,
        isNight: Boolean = true,
        start: Start = Start(),
        part: Part = Part.ALL,
    ): Picture = app.draw(time, width, height, 2.0, isNight, start, part).also { it.png.save(name) }

    private fun layers(mayMove: Boolean): List<Layer> =
        app.drawLayers(time, 384.0, 220.0, 2.0, true, Start(), mayMove, isRefreshing = false).layers

    @Test
    fun showsThePlaceTheCurrentWeatherAndThreeDays() {
        seed()
        assertContains(draw("widget", height = 118.0).description, "$PLACE, Cloudy, 25°, Wed, ")
    }

    @Test
    fun turnsDaysAndHours() {
        seed()
        store.hoursShown = 24
        store.daysShown = 7
        store.showsTemperatureLine = true
        store.showsSunTimes = true
        store.showsChanceOfRain = true
        store.showsRefreshButton = true
        store.showsSettingsButton = true
        val clicks = draw("everything").clicks.map { it.action }
        assertContains(clicks, WeatherApp.REFRESH)
        assertContains(clicks, WeatherApp.SETTINGS)
        assertEquals(setOf(Start(day = 3), Start(hour = 6)), clicks.mapNotNull(app::startAfter).toSet())
        val turned = draw("everything-turned", start = Start(day = 2, hour = 5)).clicks
        assertEquals(4, turned.mapNotNull { app.startAfter(it.action) }.size)
        draw("everything-medium", 329.0, 155.0)
        draw("everything-large", 329.0, 345.0)
        draw("everything-content", part = Part.CONTENT)
        draw("everything-background", part = Part.BACKGROUND)
    }

    @Test
    fun showsEveryIconPackByDayAndNight() {
        seed()
        store.hoursShown = 12
        for (pack in IconPack.entries) {
            store.look = store.look.copy(icons = pack, theme = WidgetTheme.PHONE)
            for (isNight in listOf(true, false)) {
                val name = "${pack.name.lowercase()}-${if (isNight) "night" else "day"}"
                draw("icons-$name", isNight = isNight)
                assertNotNull(app.summary(time, isNight)).icon.save("menu-$name")
            }
        }
    }

    @Test
    fun showsTheWeatherBehind() {
        store.hoursShown = 12
        store.look = store.look.copy(sky = SkyBackground.STILL)
        for (condition in Condition.entries) {
            for ((time, hours) in listOf("day" to 3L, "night" to 14L)) {
                seed(SAMPLE_TIME.plus(Duration.ofHours(hours)), condition)
                draw("sky-${condition.name.lowercase()}-$time")
            }
        }
    }

    @Test
    fun movesWhatMovesOnAndroid() {
        store.look = store.look.copy(sky = SkyBackground.MOVING, movesIcons = true, icons = IconPack.WATERCOLOR)
        for (condition in Condition.entries) {
            for (hours in listOf(3L, 14L)) {
                seed(SAMPLE_TIME.plus(Duration.ofHours(hours)), condition)
                val moving = layers(mayMove = true).flatMap { it.withInner() }.mapNotNull { it.movement }
                assertTrue(moving.isNotEmpty(), condition.name)
                assertTrue(
                    moving.all { movement ->
                        movement.poses.any {
                            it.a != 1.0 || it.x != 0.0 || it.y != 0.0 ||
                                it.opacity != 1.0
                        }
                    },
                )
            }
        }
        assertNull(layers(mayMove = false).single().movement)
    }

    @Test
    fun turnsTheSunAroundTheTopRightCorner() {
        store.look = store.look.copy(sky = SkyBackground.MOVING)
        seed(SAMPLE_TIME.plus(Duration.ofHours(3)), Condition.CLEAR)
        val sun = layers(mayMove = true).flatMap { it.withInner() }.first { it.width == 480.0 }
        assertEquals(384.0 to 0.0, sun.x + sun.width / 2 to sun.y + sun.height / 2)
    }

    @Test
    fun drawsEachPartOfAStillPictureAtItsOwnPlace() {
        fun pictureOf(vararg places: Float) =
            Layers(1f)
                .apply {
                    val still = stillPicture(RectF(0f, 0f, 40f, 40f))
                    places.forEach { place -> still.draw(place, place) { it.drawRect(0f, 0f, 9f, 9f, Paint()) } }
                }.toList()
                .single()
                .png
        assertEquals(pictureOf(20f, 5f), pictureOf(5f, 20f))
        assertNotEquals(pictureOf(5f), pictureOf(5f, 20f))
    }

    private fun Layer.withInner(): List<Layer> = listOf(this) + layers.flatMap { it.withInner() }

    @Test
    fun saysWhenThereIsNoWeather() {
        assertNull(app.summary(time, isNight = true))
        draw("without-weather")
    }

    @Test
    fun summarizesForTheMenuBar() {
        seed()
        val summary = assertNotNull(app.summary(time, isNight = true))
        assertEquals("25°", summary.temperature)
        assertEquals("$PLACE, Cloudy", summary.description)
    }

    @Test
    fun showsTheAndroidAppsSettings() {
        store.showsTemperatureLine = true
        val sections = app.settings()
        val rows = sections.flatMap { it.rows }
        assertEquals("Place", sections.first().title)
        assertEquals(Control.entries.toSet(), rows.map { it.control }.toSet())
        val days = rows.first { it.label == "Days to show" }
        assertEquals("3", days.choices[days.value])
        days.value = 6
        assertEquals(7, store.daysShown)
    }

    @Test
    fun getsWiderForMoreDays() {
        seed()
        store.hoursShown = 24
        store.showsChanceOfRain = true
        store.temperatureUnit = TemperatureUnit.FAHRENHEIT
        assertEquals(440.0, app.designWidth)
        store.daysShown = 7
        for (days in 4..7) {
            store.daysPerLine = days
            draw("days-$days", app.designWidth, app.designHeight)
            draw("days-$days-medium", 345.0, 162.0)
        }
        assertTrue(app.designWidth > 700)
        store.daysPerLine = 3
        store.hoursPerLine = 12
        draw("hours-12", app.designWidth, app.designHeight)
    }

    @Test
    fun takesTheSettingsToAnotherMac() {
        val home = City(Place("New York, NY", 40.7, -74.0), "1 Main St")
        store.saveFavorite("Home", home)
        store.idShownWhenAway = store.favorites.single().id
        store.daysShown = 6
        store.look = store.look.copy(isFrosted = true, icons = IconPack.WATERCOLOR)
        seed()
        val file = app.settingsText(mapOf("opens_at_login" to true))
        assertTrue("forecast" !in file, file)

        val other = WeatherApp(NSTemporaryDirectory() + NSUUID().UUIDString, folder("RESOURCES"))
        other.store.showsSunTimes = false
        assertEquals(mapOf("opens_at_login" to true), other.readSettings(file))
        assertEquals(store.favorites, other.store.favorites)
        assertEquals(store.idShownWhenAway, other.store.idShownWhenAway)
        assertEquals(store.place, other.store.place)
        assertEquals(6, other.store.daysShown)
        assertEquals(store.look, other.store.look)
        assertTrue(other.store.showsSunTimes)
        assertEquals(file, other.settingsText(mapOf("opens_at_login" to true)))

        other.readSettings("""{"days_shown": 6}""")
        assertEquals(emptyList(), other.store.favorites)
        assertNull(other.store.idShownWhenAway)
    }

    @Test
    fun leavesOutSettingsWithoutSense() {
        store.daysShown = 6
        assertNull(app.readSettings("{ days_shown"))
        assertEquals(6, store.daysShown)
        val some =
            """{"days_shown": 5, "days_per_line": 0, "icon_pack": "NONE", "favorites": [1], "../x": 1, "mac": {"a": 1}}"""
        assertEquals(emptyMap(), app.readSettings(some))
        assertEquals(5, store.daysShown)
        assertEquals(4, store.daysPerLine)
        assertEquals(IconPack.CLASSIC, store.look.icons)
        assertEquals(emptyList(), store.favorites)
    }

    @Test
    fun readsTextsAsJavaDoes() {
        // "A", a letter that isn't in UTF-8, and "B".
        assertEquals("A\uFFFDB", NSData.create("QelC", 0u)?.toText())
        assertEquals("a%2Cb+c", java.net.URLEncoder.encode("a,b c", "UTF-8"))
        assertEquals("40.7", "%.1f".format(Locale.ROOT, 40.71))
    }
}
