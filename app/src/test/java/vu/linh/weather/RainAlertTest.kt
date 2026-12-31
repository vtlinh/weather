package vu.linh.weather

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class RainAlertTest {
    private val context = RuntimeEnvironment.getApplication()
    private val store = WeatherStore(context)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))

    /** On December 23, or on the 24th from hour 24 on. */
    private fun at(
        hour: Int,
        minute: Int = 0,
    ): Instant =
        LocalDateTime
            .of(2026, 12, 23, 0, minute)
            .plusHours(hour.toLong())
            .atZone(ZoneId.of("America/New_York"))
            .toInstant()

    /** A dry forecast but for [codes], WMO codes by hour as in [at], and the [chance] of them. */
    private fun forecast(
        vararg codes: Pair<Int, Int>,
        chance: Int = 80,
        fetchedAt: Instant = SAMPLE_TIME,
    ) {
        val json = JSONObject(sample("forecast.json"))
        val hourly = json.getJSONObject("hourly")
        val count = hourly.getJSONArray("time").length()

        // The sample starts at 9 AM, and what falls until 10 AM has the time 10 AM.
        fun byHour(value: (Int?) -> Number) = JSONArray(List(count) { value(codes.toMap()[it + 8]) })
        hourly.put("weather_code", byHour { it ?: 0 })
        hourly.put("precipitation", byHour { if (it == null) 0.0 else 1.0 })
        hourly.put("precipitation_probability", byHour { if (it == null) 0 else chance })
        store.saveForecast(FetchedForecast(NEW_YORK.name, json.toString(), fetchedAt))
    }

    private fun shown(): List<String> =
        shadowOf(notifications).allNotifications.map {
            "${it.extras.getString(Notification.EXTRA_TITLE)}, ${it.extras.getString(Notification.EXTRA_TEXT)}"
        }

    private fun alarmAt(): Instant? =
        alarms.scheduledAlarms.singleOrNull()?.let { Instant.ofEpochMilli(it.triggerAtMs) }

    @Test
    fun `waits until shortly before the rain, then tells of it once`() {
        forecast(15 to 63, 16 to 61, 18 to 61)
        RainAlert.update(context, at(10))
        assertEquals(emptyList<String>(), shown())
        assertEquals(at(13, 30), alarmAt())

        RainAlert.update(context, at(13, 30))
        assertEquals("a dry hour doesn't end it", listOf("Rain around 3 PM, Until about 7 PM"), shown())

        notifications.cancelAll()
        for (start in listOf(16, 19)) {
            forecast(start to 61, start + 1 to 61)
            RainAlert.update(context, at(start - 1))
            assertEquals("the same rain, later", emptyList<String>(), shown())
        }
    }

    @Test
    fun `goes away when the rain is over`() {
        forecast(12 to 71)
        RainAlert.update(context, at(11))
        assertEquals(listOf("Snow around 12 PM, Until about 1 PM"), shown())
        assertEquals(Duration.ofHours(2).toMillis(), shadowOf(notifications).allNotifications.single().timeoutAfter)
    }

    @Test
    fun `tells of the next rain of the same day, too`() {
        forecast(11 to 61, 17 to 95)
        RainAlert.update(context, at(10))
        assertEquals("its alarm is set already", at(15, 30), alarmAt())
        RainAlert.update(context, at(16))
        assertEquals(listOf("Thunderstorm around 5 PM, Until about 6 PM"), shown())
    }

    @Test
    fun `names a storm that comes later in the rain, and the day it ends if that is another`() {
        forecast(*(20..26).map { it to if (it == 23) 95 else 61 }.toTypedArray())
        RainAlert.update(context, at(19))
        assertEquals(listOf("Thunderstorm around 8 PM, Until about Thu 3 AM"), shown())
    }

    @Test
    fun `lets the person sleep`() {
        forecast(22 to 63, 23 to 63)
        RainAlert.update(context, at(21))
        forecast(28 to 63, 29 to 63, 30 to 63, 31 to 63, 32 to 63)
        RainAlert.update(context, at(27))
        assertEquals("neither at night nor of what started then", emptyList<String>(), shown())
        assertNull(alarmAt())

        forecast(32 to 63)
        RainAlert.update(context, at(30, 45))
        assertEquals(emptyList<String>(), shown())
        assertEquals("rain at 8 AM, told of at 7", at(31), alarmAt())
    }

    @Test
    fun `stays silent about rain that is unlikely, has started, or comes from an old forecast`() {
        forecast(12 to 63, chance = 40)
        RainAlert.update(context, at(11))
        forecast(11 to 63, 12 to 63)
        RainAlert.update(context, at(11, 5))
        forecast(36 to 63)
        RainAlert.update(context, at(36).minusSeconds(60))
        assertEquals(emptyList<String>(), shown())
        assertNull(alarmAt())
    }

    @Test
    fun `tells of rain that starts as the person gets up, also after some in the night`() {
        forecast(31 to 63)
        RainAlert.update(context, at(31, 2))
        assertEquals(listOf("Rain around 7 AM, Until about 8 AM"), shown())

        notifications.cancelAll()
        store.toldOfRainUntil = Instant.EPOCH
        forecast(30 to 63, 32 to 63)
        RainAlert.update(context, at(31, 2))
        assertEquals(listOf("Rain around 8 AM, Until about 9 AM"), shown())
    }

    @Test
    fun `tells of the rain after all once notifications are allowed`() {
        forecast(12 to 63)
        shadowOf(notifications).setNotificationsEnabled(false)
        RainAlert.update(context, at(11))
        notifications.cancelAll()
        shadowOf(notifications).setNotificationsEnabled(true)
        RainAlert.update(context, at(11, 10))
        assertEquals(listOf("Rain around 12 PM, Until about 1 PM"), shown())
    }

    @Test
    fun `forgets the alarm when the rain is no longer expected`() {
        forecast(15 to 63)
        RainAlert.update(context, at(10))
        forecast()
        RainAlert.update(context, at(11))
        assertNull(alarmAt())
    }

    @Test
    fun `tells of rain in another city, whatever it told of the last`() {
        forecast(12 to 63, 13 to 63, 14 to 63)
        RainAlert.update(context, at(11))
        store.pickCity(Place("Boston, MA", 42.36, -71.06))
        RainAlert.update(context, at(11, 1))
        assertEquals(emptyList<String>(), shown())
        forecast(13 to 63)
        RainAlert.update(context, at(12))
        assertTrue(shown().toString(), shown().single().startsWith("Rain around 1 PM"))
    }
}
