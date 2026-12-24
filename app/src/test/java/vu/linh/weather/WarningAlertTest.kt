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
        store.warnings = listOf(warning("Flood Watch", from = 9, until = 15))
        WarningAlert.update(context, at(10))
        assertEquals(listOf("Flood Watch, Until Wed 3 PM"), shown())
        assertEquals(Duration.ofHours(5).toMillis(), shadowOf(notifications).allNotifications.single().timeoutAfter)

        notifications.cancelAll()
        store.warnings = listOf(warning("Flood Watch", from = 10, until = 20))
        WarningAlert.update(context, at(14))
        WarningAlert.update(context, at(16))
        assertEquals(emptyList<String>(), shown())

        store.warnings = listOf(warning("Flood Watch", from = 26, until = 30))
        WarningAlert.update(context, at(20))
        assertEquals("another one", listOf("Flood Watch, Thu 2 AM to Thu 6 AM"), shown())
    }

    @Test
    fun `tells of the worst one, and again when it gets worse`() {
        store.warnings =
            listOf(warning("Wind Advisory", 9, 18, Severity.MODERATE), warning("Winter Storm Warning", 12, 30))
        WarningAlert.update(context, at(10))
        assertEquals(listOf("Winter Storm Warning, Wed 12 PM to Thu 6 AM · 1 more warning"), shown())

        store.warnings =
            listOf(
                warning("Wind Advisory", 9, 18, Severity.MODERATE),
                warning("Wind Advisory", 9, 18, Severity.EXTREME),
            )
        assertEquals(
            "the milder one says nothing more",
            listOf(Severity.EXTREME),
            store.warnings.map(Warning::severity),
        )
        WarningAlert.update(context, at(11))
        assertEquals(listOf("Wind Advisory, Until Wed 6 PM"), shown())
    }

    @Test
    fun `waits for the day before, and for the morning unless it is extreme`() {
        store.warnings = listOf(warning("Heat Advisory", from = 40, until = 44))
        WarningAlert.update(context, at(12))
        assertEquals("more than a day ahead", emptyList<String>(), shown())
        WarningAlert.update(context, at(22))
        assertEquals("the person sleeps", emptyList<String>(), shown())
        WarningAlert.update(context, at(24 + 7))
        assertEquals(listOf("Heat Advisory, Thu 4 PM to Thu 8 PM"), shown())

        store.warnings = listOf(warning("Tornado Warning", from = 27, until = 28, Severity.EXTREME))
        WarningAlert.update(context, at(27, 15))
        assertEquals(listOf("Tornado Warning, Until Thu 4 AM"), shown())
    }

    @Test
    fun `goes away when the warning is lifted or the place changes`() {
        store.warnings = listOf(warning("Flood Watch", from = 9, until = 15))
        WarningAlert.update(context, at(10))
        store.warnings = emptyList()
        WarningAlert.update(context, at(11))
        assertEquals(emptyList<String>(), shown())

        store.warnings = listOf(warning("Heat Advisory", from = 9, until = 15))
        WarningAlert.update(context, at(11))
        assertEquals(1, shown().size)
        store.pickCity(Place("Boston, MA", 42.36, -71.06))
        WarningAlert.update(context, at(11))
        assertEquals(emptyList<String>(), shown())
        assertEquals(emptyList<Warning>(), store.warnings)
    }

    @Test
    fun `tells of it later when notifications weren't allowed yet`() {
        store.warnings = listOf(warning("Flood Watch", from = 9, until = 15))
        shadowOf(notifications).setNotificationsEnabled(false)
        WarningAlert.update(context, at(10))
        shadowOf(notifications).setNotificationsEnabled(true)
        notifications.cancelAll()
        WarningAlert.update(context, at(11))
        assertEquals(listOf("Flood Watch, Until Wed 3 PM"), shown())
    }

    @Test
    fun `asks the weather service of the United States about places there`() {
        val asked = mutableListOf<String>()
        WarningUpdater.refresh(context, SAMPLE_TIME) { url ->
            asked += url
            sample("us_warnings.json")
        }
        assertEquals(listOf("https://api.weather.gov/alerts/active?status=actual&point=40.714,-74.006"), asked)
        val (storm, wind) = store.warnings
        assertEquals("Winter Storm Watch", storm.event)
        assertEquals(at(24 + 7)..at(48 + 1), storm.start..storm.end)
        assertEquals(
            "* WHAT...Heavy snow possible. Total snow accumulations between 6 and 9 inches possible.\n\n" +
                "* WHERE...New York City.\n\nMonitor the latest forecasts for updates on this situation.",
            storm.text,
        )
        assertEquals(Warning("Wind Advisory", Severity.MODERATE, at(3, 12), at(18, 30), "Gusts up to 50 mph."), wind)

        WarningUpdater.refresh(context, SAMPLE_TIME) { throw IOException("Offline") }
        assertEquals("the last ones stay", 2, store.warnings.size)
    }

    @Test
    fun `forgets those of another country`() {
        store.savePhonePlace(NEW_YORK)
        store.followPhone()
        store.warnings = listOf(warning("Flood Watch", from = 9, until = 15))
        store.savePhonePlace(NEW_YORK.copy(latitude = 40.8))
        assertEquals(1, store.warnings.size)
        store.savePhonePlace(Place("Toronto, Canada", 43.65, -79.38))
        assertEquals(emptyList<Warning>(), store.warnings)
    }
}
