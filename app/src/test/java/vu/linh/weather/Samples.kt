package vu.linh.weather

import java.time.Instant

val LONDON = Place("London, United Kingdom", 51.50853, -0.12574)

/** When forecast.json's current weather is from: a Wednesday. */
val SAMPLE_TIME: Instant = Instant.parse("2026-12-23T14:00:00Z")

fun sample(name: String): String = checkNotNull(Place::class.java.getResource("/$name")).readText()
