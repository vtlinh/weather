package vu.linh.weather

import android.app.Notification
import android.app.NotificationManager
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class WarningAlertTest {
    private val context = RuntimeEnvironment.getApplication()
    private val store = WeatherStore(context)
    private val notifications = context.getSystemService(NotificationManager::class.java)

    /** On December 23, a Wednesday, or on the 24th from hour 24 on. */
    private fun at(
        hour: Int,
        minute: Int = 0,
    ): Instant =
        LocalDateTime
            .of(2026, 12, 23, 0, minute)
            .plusHours(hour.toLong())
            .atZone(ZoneId.of("America/New_York"))
            .toInstant()

    private fun warning(
        event: String,
        from: Int,
        until: Int,
        severity: Severity = Severity.SEVERE,
    ) = Warning(event, severity, at(from), at(until), text = "")

    private fun shown(): List<String> =
        shadowOf(notifications).allNotifications.map {
            "${it.extras.getString(Notification.EXTRA_TITLE)}, ${it.extras.getString(Notification.EXTRA_TEXT)}"
        }

    @Before
    fun setUp() {
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
    }

    @Test
    fun `tells of a warning once, also when it is extended`() {
        store.saveWarnings(NEW_YORK, listOf(warning("Flood Watch", from = 9, until = 15)))
        WarningAlert.update(context, at(10))
        assertEquals(listOf("Flood Watch until 3 PM, "), shown())
        assertEquals(Duration.ofHours(5).toMillis(), shadowOf(notifications).allNotifications.single().timeoutAfter)

        notifications.cancelAll()
        store.saveWarnings(NEW_YORK, listOf(warning("Flood Watch", from = 10, until = 20)))
        WarningAlert.update(context, at(14))
        WarningAlert.update(context, at(16))
        assertEquals(emptyList<String>(), shown())

        store.saveWarnings(NEW_YORK, listOf(warning("Flood Watch", from = 26, until = 30)))
        WarningAlert.update(context, at(20))
        assertEquals("another one", listOf("Flood Watch until 6 AM Thursday, From 2 AM Thursday"), shown())
    }

    @Test
    fun `tells of the worst one, and again when it gets worse`() {
        store.saveWarnings(
            NEW_YORK,
            listOf(warning("Wind Advisory", 9, 18, Severity.MODERATE), warning("Winter Storm Warning", 12, 30)),
        )
        WarningAlert.update(context, at(10))
        assertEquals(listOf("Winter Storm Warning until 6 AM Thursday, From 12 PM · 1 more warning"), shown())

        store.saveWarnings(
            NEW_YORK,
            listOf(
                warning("Wind Advisory", 9, 18, Severity.MODERATE),
                warning("Wind Advisory", 9, 18, Severity.EXTREME),
            ),
        )
        assertEquals(
            "the milder one says nothing more",
            listOf(Severity.EXTREME),
            store.warnings().map(Warning::severity),
        )
        WarningAlert.update(context, at(11))
        assertEquals(listOf("Wind Advisory until 6 PM, "), shown())
    }

    @Test
    fun `tells of a foreign one in English, and not again when the app learns to`() {
        val heat = warning("Onda de Calor", from = 9, until = 15)
        store.saveWarnings(NEW_YORK, listOf(heat, warning("Ola de calor", from = 9, until = 18)))
        WarningAlert.update(context, at(10))
        assertEquals("two names for the same", listOf("Heat wave until 3 PM, "), shown())

        notifications.cancelAll()
        store.toldOfWarnings = mapOf("NY SEVERE Onda de Calor" to heat.end)
        store.saveWarnings(NEW_YORK, listOf(heat))
        WarningAlert.update(context, at(11))
        assertEquals("told by its own name before", emptyList<String>(), shown())
    }

    @Test
    fun `names the day only when the warning ends on another one`() {
        val zone = ZoneId.of("America/New_York")

        fun titleAt(
            now: Instant,
            until: Int,
        ) = warning("Flood Watch", from = 9, until).titleUntilEnd(context, now, zone)
        assertEquals("Flood Watch until 11 PM", titleAt(at(10), until = 23))
        assertEquals("Flood Watch until 6 AM tomorrow", titleAt(at(23), until = 30))
        assertEquals("after midnight", "Flood Watch until 6 AM", titleAt(at(24), until = 30))
        assertEquals("Flood Watch until 6 AM Friday", titleAt(at(10), until = 54))

        fun startAt(hour: Int) = warning("Flood Watch", from = 34, until = 54).startText(context, at(hour), zone)
        assertEquals("From 10 AM tomorrow", startAt(10))
        assertEquals("From 10 AM", startAt(24))
        assertEquals(null, startAt(34))
    }

    @Test
    fun `waits for the day before, and for the morning unless it is extreme`() {
        store.saveWarnings(NEW_YORK, listOf(warning("Heat Advisory", from = 40, until = 44)))
        WarningAlert.update(context, at(12))
        assertEquals("more than a day ahead", emptyList<String>(), shown())
        WarningAlert.update(context, at(22))
        assertEquals("the person sleeps", emptyList<String>(), shown())
        WarningAlert.update(context, at(24 + 7))
        assertEquals(listOf("Heat Advisory until 8 PM, From 4 PM"), shown())

        store.saveWarnings(NEW_YORK, listOf(warning("Tornado Warning", from = 27, until = 28, Severity.EXTREME)))
        WarningAlert.update(context, at(27, 15))
        assertEquals(listOf("Tornado Warning until 4 AM, "), shown())
    }

    @Test
    fun `goes away when the warning is lifted or the place changes`() {
        store.saveWarnings(NEW_YORK, listOf(warning("Flood Watch", from = 9, until = 15)))
        WarningAlert.update(context, at(10))
        store.saveWarnings(NEW_YORK, emptyList())
        WarningAlert.update(context, at(11))
        assertEquals(emptyList<String>(), shown())

        store.saveWarnings(NEW_YORK, listOf(warning("Heat Advisory", from = 9, until = 15)))
        WarningAlert.update(context, at(11))
        assertEquals(1, shown().size)
        store.pickCity(Place("Boston, MA", 42.36, -71.06))
        WarningAlert.update(context, at(11))
        assertEquals(emptyList<String>(), shown())
        assertEquals(emptyList<Warning>(), store.warnings())
    }

    @Test
    fun `tells of it later when notifications weren't allowed yet`() {
        store.saveWarnings(NEW_YORK, listOf(warning("Flood Watch", from = 9, until = 15)))
        shadowOf(notifications).setNotificationsEnabled(false)
        WarningAlert.update(context, at(10))
        shadowOf(notifications).setNotificationsEnabled(true)
        notifications.cancelAll()
        WarningAlert.update(context, at(11))
        assertEquals(listOf("Flood Watch until 3 PM, "), shown())
    }

    @Test
    fun `tells only of the warnings where the person is, whatever the widget shows`() {
        store.saveFavorite("Home", City(Place("Boston, MA", 42.36, -71.06), "Boston, MA"))
        val home = store.favorites.single()
        val flood = listOf(warning("Flood Watch", from = 9, until = 15))
        store.saveWarnings(home.city.place, flood, home.id)
        store.showNextPlace()
        assertEquals(1, store.warnings(store.shown?.favoriteId).size)
        WarningAlert.update(context, at(10))
        assertEquals(emptyList<String>(), shown())
    }

    @Test
    fun `drops the warnings of a favorite that was removed meanwhile`() {
        store.saveFavorite("Home", City(Place("Boston, MA", 42.36, -71.06), "Boston, MA"))
        val home = store.favorites.single()
        WarningUpdater.refresh(context, SAMPLE_TIME) { url ->
            if ("42.36" in url) store.removeFavorite(home.id)
            sample("us_warnings.json")
        }
        assertEquals("of the main place", 2, store.warnings().size)
        // It gets the same number.
        store.saveFavorite("Home", home.city)
        assertEquals(home.id, store.favorites.single().id)
        assertEquals(emptyList<Warning>(), store.warnings(home.id))
    }

    @Test
    fun `asks the weather service of the United States about places there`() {
        val asked = mutableListOf<String>()
        WarningUpdater.refresh(context, SAMPLE_TIME) { url ->
            asked += url
            sample("us_warnings.json")
        }
        assertEquals(listOf("https://api.weather.gov/alerts/active?status=actual&point=40.714,-74.006"), asked)
        val (storm, wind) = store.warnings()
        assertEquals("Winter Storm Watch", storm.event)
        assertEquals(at(24 + 7)..at(48 + 1), storm.start..storm.end)
        assertEquals(
            "* WHAT...Heavy snow possible. Total snow accumulations between 6 and 9 inches possible.\n\n" +
                "* WHERE...New York City.\n\nMonitor the latest forecasts for updates on this situation.",
            storm.text,
        )
        assertEquals(Warning("Wind Advisory", Severity.MODERATE, at(3, 12), at(18, 30), "Gusts up to 50 mph."), wind)

        WarningUpdater.refresh(context, SAMPLE_TIME) { throw IOException("Offline") }
        assertEquals("the last ones stay", 2, store.warnings().size)
    }

    @Test
    fun `asks the feeds of the country that the place is in, however that is called`() {
        val asked = mutableListOf<String>()

        fun askFor(place: Place) {
            asked.clear()
            store.pickCity(place)
            WarningUpdater.refresh(context, SAMPLE_TIME) { url ->
                asked += url
                """{"sources": []}"""
            }
        }
        askFor(Place("Filadelfia, El Paraguay", -22.35, -60.03, countryCode = "PY"))
        assertEquals(listOf("https://alert-hub-sources.s3.amazonaws.com/json"), asked)
        askFor(Place("Atlantis", 0.0, 0.0))
        assertEquals("unknown", emptyList<String>(), asked)
        askFor(Place("New York, Nueva York", 40.71, -74.01, countryCode = "US"))
        assertEquals(1, asked.count { "api.weather.gov" in it })
        askFor(Place("San Juan, Puerto Rico", 18.47, -66.11, countryCode = "PR"))
        assertEquals(1, asked.count { "api.weather.gov" in it })
    }

    @Test
    fun `shows none of another city`() {
        store.savePhonePlace(NEW_YORK)
        store.followPhone()
        store.saveWarnings(NEW_YORK, listOf(warning("Flood Watch", from = 9, until = 15)))
        store.savePhonePlace(NEW_YORK.copy(latitude = 40.8))
        assertEquals(1, store.warnings().size)
        store.savePhonePlace(Place("Yonkers, NY", 40.93, -73.9))
        assertEquals(emptyList<Warning>(), store.warnings())
    }

    @Test
    fun `tells of the same kind of warning again only in another state or country`() {
        store.savePhonePlace(NEW_YORK)
        store.followPhone()
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val places = listOf(NEW_YORK, Place("Yonkers, NY", 40.93, -73.9), Place("Newark, NJ", 40.74, -74.17))
        val counts =
            places.map { place ->
                notifications.cancelAll()
                store.savePhonePlace(place)
                store.saveWarnings(place, listOf(warning("Flood Watch", from = 9, until = 15)))
                WarningAlert.update(context, at(10))
                shown().size
            }
        assertEquals(listOf(1, 0, 1), counts)
    }
}
