package vu.linh.weather

import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

val NEW_YORK = Place("New York, NY", 40.71427, -74.00597)

/** When forecast.json's current weather is from: a Wednesday. */
val SAMPLE_TIME: Instant = Instant.parse("2026-12-23T14:00:00Z")

fun sample(name: String): String = checkNotNull(Place::class.java.getResource("/$name")).readText()

/** forecast.json, by day or by night now, whatever the time. The sun then doesn't rise or set. */
fun sampleBy(isDay: Boolean): String {
    val json = JSONObject(sample("forecast.json"))
    json.getJSONObject("current").put("is_day", if (isDay) 1 else 0)
    if (!isDay) json.getJSONObject("daily").apply { listOf("sunrise", "sunset").forEach(::remove) }
    return json.toString()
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
