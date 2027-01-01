package vu.linh.weather

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import org.json.JSONObject
import org.robolectric.Shadows.shadowOf
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

val NEW_YORK = Place("New York, NY", 40.71427, -74.00597)
val BOSTON = Place("Boston, MA", 42.36, -71.06)

/** When forecast.json's current weather is from: a Wednesday. */
val SAMPLE_TIME: Instant = Instant.parse("2026-12-23T14:00:00Z")

/** In New York, [hour] hours after that Wednesday began. */
fun at(
    hour: Int,
    minute: Int = 0,
): Instant =
    LocalDateTime
        .of(2026, 12, 23, 0, minute)
        .plusHours(hour.toLong())
        .atZone(ZoneId.of("America/New_York"))
        .toInstant()

fun shownNotifications(context: Context): List<String> =
    shadowOf(context.getSystemService(NotificationManager::class.java)).allNotifications.map {
        "${it.extras.getString(Notification.EXTRA_TITLE)}, ${it.extras.getString(Notification.EXTRA_TEXT)}"
    }

fun sample(name: String): String = checkNotNull(Place::class.java.getResource("/$name")).readText()

/** What Open-Meteo answers to this [url] when [json] is the weather of each place in it. */
fun forecastsFor(
    url: String,
    json: String = sample("forecast.json"),
): String {
    val places =
        url
            .substringAfter("latitude=")
            .substringBefore("&")
            .split(",")
            .size
    return if (places == 1) json else List(places) { json }.joinToString(",", "[", "]")
}

/** forecast.json, to change something in it. */
fun sampleJson() = JSONObject(sample("forecast.json"))

/** The positions in the lists of these "hourly" values. */
val JSONObject.hours: IntRange get() = 0 until getJSONArray("time").length()

/** [json] as the forecast for [NEW_YORK], fetched at [time]. */
fun sampleForecast(
    json: String = sample("forecast.json"),
    time: Instant = SAMPLE_TIME,
    observed: Condition? = null,
) = FetchedForecast(NEW_YORK.name, json, time, observed)

/** As [sampleForecast], of today and just fetched. */
fun forecastOfToday() = sampleForecast(sampleFromToday(), Instant.now())

/** forecast.json, by day or by night now, whatever the time. The sun doesn't rise then. */
fun sampleBy(isDay: Boolean): String {
    val json = sampleJson()
    json.getJSONObject("current").put("is_day", if (isDay) 1 else 0)
    if (!isDay) json.stopSun()
    return json.toString()
}

/** Makes the sun of this forecast not rise, as Open-Meteo tells it: up and down at midnight. */
fun JSONObject.stopSun() {
    val daily = getJSONObject("daily")
    val dates = daily.getJSONArray("time")
    for (name in listOf("sunrise", "sunset")) {
        for (day in 0 until dates.length()) daily.getJSONArray(name).put(day, "${dates.getString(day)}T00:00")
    }
}

/** forecast.json, moved to start today, for what always shows the weather there is now. */
fun sampleFromToday(): String = sampleFrom(LocalDate.now(ZoneId.of("America/New_York")))

/** forecast.json, moved to start on [date]. */
fun sampleFrom(date: LocalDate): String {
    val days = ChronoUnit.DAYS.between(LocalDate.of(2026, 12, 23), date)
    val zone = ZoneId.of("America/New_York")
    val offset = zone.rules.getOffset(date.atTime(9, 0).atZone(zone).toInstant()).totalSeconds
    return Regex("\\d{4}-\\d{2}-\\d{2}")
        .replace(sample("forecast.json")) { LocalDate.parse(it.value).plusDays(days).toString() }
        .replace("-18000", "$offset")
}
