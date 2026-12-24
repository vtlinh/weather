package vu.linh.weather

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

val NEW_YORK = Place("New York, NY", 40.71427, -74.00597)

/** When forecast.json's current weather is from: a Wednesday. */
val SAMPLE_TIME: Instant = Instant.parse("2026-12-23T14:00:00Z")

fun sample(name: String): String = checkNotNull(Place::class.java.getResource("/$name")).readText()

/** forecast.json, moved to start today, for what always shows the weather there is now. */
fun sampleFromToday(): String {
    val daysSince = ChronoUnit.DAYS.between(LocalDate.of(2026, 12, 23), LocalDate.now(ZoneId.of("America/New_York")))
    return Regex("\\d{4}-\\d{2}-\\d{2}").replace(sample("forecast.json")) {
        LocalDate.parse(it.value).plusDays(daysSince).toString()
    }
}
