package vu.linh.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class OpenMeteoTest {
    private val weather = OpenMeteo.parseForecast(sample("forecast.json"))

    @Test
    fun `reads the current weather`() {
        assertEquals(25, weather.temperature)
        assertEquals(Condition.CLOUDY, weather.condition)
        assertTrue(weather.isDay)
    }

    @Test
    fun `shows three days starting with today`() {
        assertEquals(
            listOf(
                Day(LocalDate.of(2026, 12, 23), Condition.LIGHT_RAIN, 32, 24),
                Day(LocalDate.of(2026, 12, 24), Condition.PARTLY_CLOUDY, 31, 25),
                Day(LocalDate.of(2026, 12, 25), Condition.RAIN, 27, 23),
            ),
            weather.daysFrom(SAMPLE_TIME),
        )
    }

    @Test
    fun `an old forecast moves on with the date until it runs out`() {
        val lastDay = weather.daysFrom(Instant.parse("2026-12-29T23:59:00Z"))
        assertEquals(listOf(LocalDate.of(2026, 12, 29)), lastDay.map(Day::date))
        assertEquals(emptyList<Day>(), weather.daysFrom(Instant.parse("2026-12-30T00:00:00Z")))
    }

    @Test
    fun `asks with a rounded position and a decimal point in every language`() {
        val url = OpenMeteo.forecastUrl(LONDON)
        assertTrue(url, "latitude=51.51&longitude=-0.13&" in url)
    }

    @Test
    fun `names cities so that the same name can be told apart`() {
        val cities = OpenMeteo.parseCities(sample("cities.json"))
        assertEquals("London, United Kingdom", cities[0].place.name)
        assertEquals("London, England, United Kingdom", cities[0].fullName)
        assertEquals("London, Ontario, Canada", cities[1].fullName)
        assertEquals(emptyList<City>(), OpenMeteo.parseCities("""{"generationtime_ms":0.5}"""))
    }
}
