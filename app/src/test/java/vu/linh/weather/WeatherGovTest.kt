package vu.linh.weather

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.IOException
import java.time.Duration
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
class WeatherGovTest {
    private val store = WeatherStore(RuntimeEnvironment.getApplication())
    private val answers =
        mapOf(
            "https://api.weather.gov/points/40.714,-74.006" to
                """{"properties": {"forecastHourly": "https://api.weather.gov/gridpoints/XYZ/1,2/forecast/hourly"}}""",
            "https://api.weather.gov/gridpoints/XYZ/1,2/forecast/hourly" to sample("us_hours.json"),
        )

    private fun refresh(place: Place) {
        store.pickCity(place)
        assertTrue(
            WeatherUpdater.refresh(RuntimeEnvironment.getApplication()) { url ->
                if ("open-meteo" in url) sample("forecast.json") else answers[url] ?: throw IOException(url)
            },
        )
    }

    private fun hours(count: Int) = store.forecast!!.weather.hoursFrom(SAMPLE_TIME, count)

    @Test
    fun `reads the hours, in the place's own time`() {
        val hours = WeatherGov.parseHours(sample("us_hours.json"))
        assertEquals(BetterHour(LocalDateTime.of(2026, 12, 23, 9, 0), Condition.CLOUDY, 215 / 9.0, 10), hours.first())
        assertNull(hours.last().chanceOfRain)
        assertEquals(hours, WeatherGov.parseHours(WeatherGov.trim(sample("us_hours.json"))))
        assertThrows(JSONException::class.java) { WeatherGov.parseHours("{}") }
    }

    @Test
    fun `replaces the hours it knows in the United States`() {
        refresh(NEW_YORK)
        // From 76 to 84 °F, then Open-Meteo's.
        assertEquals(24.4, hours(1).single().temperature, 0.05)
        assertEquals(
            listOf(Condition.PARTLY_CLOUDY, Condition.CLOUDY, Condition.LIGHT_RAIN),
            hours(3).map(Hour::condition),
        )
        assertEquals(Condition.RAIN, hours(10).last().condition)
        store.showsFeelsLike = true
        assertEquals("two degrees warmer, as Open-Meteo says", 26.4, hours(1).single().temperature, 0.05)
    }

    @Test
    fun `keeps the last hours for a while when new ones don't come`() {
        fun save(
            hoursLater: Long,
            usHours: String?,
        ) = store.saveForecast(
            FetchedForecast(
                NEW_YORK.name,
                sample("forecast.json"),
                SAMPLE_TIME.plus(Duration.ofHours(hoursLater)),
                usHours = usHours,
            ),
        )
        save(0, sample("us_hours.json"))
        val known = hours(3)
        save(3, null)
        assertEquals(known, hours(3))
        save(5, null)
        assertEquals(known, hours(3))
        save(6, null)
        assertNotEquals(known, hours(3))
    }

    @Test
    fun `never keeps the hours of another address in the same city`() {
        fun save(usHours: String?) =
            store.saveForecast(
                FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME, usHours = usHours),
            )
        store.pickCity(NEW_YORK)
        save(sample("us_hours.json"))
        val old = hours(3)
        store.pickCity(NEW_YORK.copy(latitude = 40.7484))
        save(null)
        assertNotEquals(old, hours(3))
    }

    @Test
    fun `leaves other countries and a missing answer to Open-Meteo`() {
        refresh(Place("Paris, France", 40.714, -74.006))
        val expected = OpenMeteo.parseForecast(sample("forecast.json")).hoursFrom(SAMPLE_TIME, 48)
        assertEquals(expected, hours(48))
        refresh(Place("Albany, NY", 42.65, -73.75))
        assertEquals(expected, hours(48))
    }

    @Test
    fun `knows the words of the forecast`() {
        val words =
            mapOf(
                "Sunny" to Condition.CLEAR,
                "Mostly Clear" to Condition.CLEAR,
                "Partly Sunny" to Condition.PARTLY_CLOUDY,
                "Mostly Cloudy" to Condition.CLOUDY,
                "Patchy Fog" to Condition.FOG,
                "Slight Chance Rain Showers" to Condition.LIGHT_RAIN,
                "Rain Showers Likely" to Condition.RAIN,
                "Chance Showers And Thunderstorms" to Condition.THUNDERSTORM,
                "Rain And Snow Likely" to Condition.SNOW,
                "Haze" to null,
            )
        assertEquals(words, words.mapValues { WeatherGov.conditionOf(it.key) })
    }
}
