package vu.linh.weather

import android.graphics.Paint
import android.graphics.RectF
import android.widget.Layer
import android.widget.Layers
import kotlinx.cinterop.toKString
import platform.Foundation.NSData
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.Foundation.writeToFile
import platform.posix.getenv
import java.io.File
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

private fun folder(name: String) = checkNotNull(getenv(name)).toKString()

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
        firstDay: Int = 0,
        firstHour: Int = 0,
        part: Part = Part.ALL,
    ): Picture = app.draw(time, width, height, 2.0, isNight, firstDay, firstHour, part).also { it.png.save(name) }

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
        assertContains(clicks, "refresh")
        assertContains(clicks, "settings")
        assertEquals(2, clicks.count { it.startsWith("turn/") }, clicks.toString())
        val turned = draw("everything-turned", firstDay = 2, firstHour = 5).clicks
        assertEquals(4, turned.count { it.action.startsWith("turn/") })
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
                val layers =
                    app
                        .drawLayers(
                            time,
                            384.0,
                            220.0,
                            2.0,
                            true,
                            0,
                            0,
                            mayMove = true,
                            isRefreshing = false,
                        ).layers
                val moving = layers.flatMap { it.withInner() }.mapNotNull { it.movement }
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
        val still = app.drawLayers(time, 384.0, 220.0, 2.0, true, 0, 0, mayMove = false, isRefreshing = false).layers
        assertEquals(1, still.size)
        assertNull(still.single().movement)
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
    fun knowsJavaDatesAndTexts() {
        assertEquals("a%2Cb+c", java.net.URLEncoder.encode("a,b c", "UTF-8"))
        assertEquals("40.7", "%.1f".format(Locale.ROOT, 40.71))
    }
}
