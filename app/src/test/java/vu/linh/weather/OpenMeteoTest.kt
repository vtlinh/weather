package vu.linh.weather

import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class OpenMeteoTest {
    private val weather = OpenMeteo.parseForecast(sample("forecast.json"))

    @Test
    fun `reads the current weather`() {
        assertEquals(24.6, weather.temperature, 0.0)
        assertEquals(Condition.CLOUDY, weather.condition)
        assertTrue(weather.isDay)
    }

    private fun daysAt(
        hour: Int,
        count: Int = 3,
    ) = weather.daysFrom(SAMPLE_TIME.plus(Duration.ofHours(hour - 9L)), count)

    @Test
    fun `sums up only waking hours, with their average chance of rain, and today only those left`() {
        assertEquals(
            listOf(
                Day(LocalDate.of(2026, 12, 23), Condition.CLOUDY, 31.6, 24.6, 24, sunrise = SUNRISE, sunset = SUNSET),
                // Not the storm at 1 AM.
                Day(
                    LocalDate.of(2026, 12, 24),
                    Condition.PARTLY_CLOUDY,
                    31.2,
                    26.1,
                    9,
                    sunrise = SUNRISE,
                    sunset = SUNSET,
                ),
                Day(LocalDate.of(2026, 12, 25), Condition.RAIN, 27.4, 23.8, 63, sunrise = SUNRISE, sunset = SUNSET),
            ),
            daysAt(9),
        )
        val evening = daysAt(19).first()
        assertEquals("of 70 and 15", 43, evening.chanceOfRain)
        assertTrue("${evening.high}", evening.high < 29)
    }

    @Test
    fun `starts with the night after 9 PM, until 7 AM`() {
        for ((hour, date, chance) in listOf(Triple(21, 23, 37), Triple(25, 24, 52))) {
            val (night, nextDay) = daysAt(hour)
            assertEquals(LocalDate.of(2026, 12, date), night.date)
            assertTrue(night.isNight)
            assertEquals(chance, night.chanceOfRain)
            assertEquals(LocalDate.of(2026, 12, 24), nextDay.date)
            assertEquals(Condition.PARTLY_CLOUDY, nextDay.condition)
        }
        assertEquals(false, daysAt(20).first().isNight)
    }

    @Test
    fun `takes the whole day where hours are missing`() {
        val last = daysAt(9, count = 4).last()
        assertEquals(LocalDate.of(2026, 12, 26), last.date)
        assertEquals(Condition.THUNDERSTORM, last.condition)
    }

    @Test
    fun `shows the hours from the next full one`() {
        val hours = weather.hoursFrom(SAMPLE_TIME.plusSeconds(600), 4)
        assertEquals(listOf(10, 11, 12, 13), hours.map { it.time.hour })
        // A likely storm without a drop is only its clouds.
        val expected = listOf(Condition.PARTLY_CLOUDY, Condition.CLOUDY, Condition.CLOUDY, Condition.CLOUDY)
        assertEquals(expected, hours.map(Hour::condition))
        assertEquals(26.4, hours.first().temperature, 0.0)
    }

    @Test
    fun `an hour has the rain, its chance and the gusts that the forecast gives for its end`() {
        val json = JSONObject(sample("forecast.json"))
        val hourly = json.getJSONObject("hourly")
        // The sample starts at 9 AM. From noon to 1 PM it rains, and the sun shines before and after that.
        for (hour in 0..5) {
            val isEnd = hour == 4
            hourly.getJSONArray("weather_code").put(hour, if (isEnd) 63 else 0)
            hourly.getJSONArray("cloud_cover").put(hour, 0)
            hourly.getJSONArray("precipitation").put(hour, if (isEnd) 2.0 else 0.0)
            hourly.getJSONArray("precipitation_probability").put(hour, if (isEnd) 90 else 0)
            hourly.getJSONArray("wind_gusts_10m").put(hour, if (isEnd) 70 else 10)
        }
        val hours = OpenMeteo.parseForecast(json.toString()).hoursFrom(SAMPLE_TIME, 4)
        assertEquals(listOf(10, 11, 12, 13), hours.map { it.time.hour })
        assertEquals(
            listOf(Condition.CLEAR, Condition.CLEAR, Condition.RAIN, Condition.CLEAR),
            hours.map(Hour::condition),
        )
        assertEquals(listOf(0, 0, 90, 0), hours.map(Hour::chanceOfRain))
        assertEquals(listOf(10.0, 10.0, 70.0, 10.0), hours.map(Hour::gusts))
    }

    @Test
    fun `moves the hours and the sun along when the clocks change`() {
        // Summer time ends in New York on November 1, 2026, and the forecast goes on counting in it.
        val json = JSONObject(sampleFrom(LocalDate.of(2026, 10, 31)))
        val weather = OpenMeteo.parseForecast(json.toString())
        val evening = Instant.parse("2026-11-01T03:30:00Z")
        assertEquals(listOf(0, 1, 1, 2, 3), weather.hoursFrom(evening, 5).map { it.time.hour })
        assertEquals(listOf(SUNRISE, SUNRISE.minusHours(1)), weather.daysFrom(SAMPLE_OCTOBER, 2).map(Day::sunrise))
    }

    /** Every hour the same, but for the chance of rain in [everyOther]. */
    private fun sameHours(
        code: Int,
        chance: Int,
        everyOther: Int = chance,
        millimeters: Double = 0.0,
        clouds: Int = 50,
        celsius: Double = 25.0,
        felt: Double = celsius,
        feelsLike: Boolean = false,
    ): Weather {
        val json = JSONObject(sample("forecast.json"))
        val hourly = json.getJSONObject("hourly")
        val values =
            mapOf(
                "weather_code" to code,
                "precipitation" to millimeters,
                "cloud_cover" to clouds,
                "temperature_2m" to celsius,
                "apparent_temperature" to felt,
            )
        for ((name, value) in values) {
            for (hour in 0 until hourly.getJSONArray("time").length()) hourly.getJSONArray(name).put(hour, value)
        }
        val chances = hourly.getJSONArray("precipitation_probability")
        for (hour in 0 until chances.length()) chances.put(hour, if (hour % 2 == 0) chance else everyOther)
        return OpenMeteo.parseForecast(json.toString(), feelsLike)
    }

    /** What the hours and the day of [weather] show. */
    private fun check(
        expected: Condition,
        weather: Weather,
    ) {
        assertEquals(expected, weather.shownDuring(weather.hoursFrom(SAMPLE_TIME, 1).single()))
        assertEquals(expected, weather.daysFrom(SAMPLE_TIME, 1).single().condition)
    }

    @Test
    fun `a dry hour or day shows rain or snow when that is likely`() {
        check(Condition.CLEAR, sameHours(code = 0, chance = 49))
        check(Condition.POSSIBLE_RAIN, sameHours(code = 0, chance = 50))
        check(Condition.POSSIBLE_RAIN, sameHours(code = 2, chance = 50))
        check(Condition.LIGHT_RAIN, sameHours(code = 3, chance = 50))
        check(Condition.FOG, sameHours(code = 45, chance = 50))
        check(Condition.POSSIBLE_SNOW, sameHours(code = 0, chance = 50, celsius = 0.0))
        check(Condition.SNOW, sameHours(code = 3, chance = 50, celsius = 1.0))
        for (feelsLike in listOf(false, true)) {
            val chilly = sameHours(code = 0, chance = 50, celsius = 4.0, felt = -2.0, feelsLike = feelsLike)
            check(Condition.POSSIBLE_RAIN, chilly)
        }
    }

    @Test
    fun `rain that is unlikely shows only its clouds`() {
        for ((code, rain) in listOf(51 to Condition.LIGHT_RAIN, 63 to Condition.RAIN)) {
            for ((clouds, dry) in listOf(
                10 to Condition.CLEAR,
                27 to Condition.PARTLY_CLOUDY,
                90 to Condition.CLOUDY,
            )) {
                val unlikely = sameHours(code, chance = 29, millimeters = 0.1, clouds = clouds)
                check(dry, unlikely)
                assertEquals("once it is the forecast for now", dry, unlikely.forecastFor(SAMPLE_TIME).condition)
                check(rain, sameHours(code, chance = 30, millimeters = 0.1, clouds = clouds))
            }
        }
    }

    @Test
    fun `snow and storms show at any chance`() {
        check(Condition.SNOW, sameHours(code = 71, chance = 4, millimeters = 2.0))
        check(Condition.THUNDERSTORM, sameHours(code = 95, chance = 4, millimeters = 2.0))
    }

    @Test
    fun `a day goes by its average chance, whatever that of its hours`() {
        val weather = sameHours(code = 51, chance = 4, everyOther = 30, millimeters = 0.1)
        val hours = weather.hoursFrom(SAMPLE_TIME, 2).map(weather::shownDuring)
        assertEquals(setOf(Condition.PARTLY_CLOUDY, Condition.LIGHT_RAIN), hours.toSet())
        val day = weather.daysFrom(SAMPLE_TIME, 2).last()
        assertEquals(17, day.chanceOfRain)
        assertEquals(Condition.PARTLY_CLOUDY, day.condition)
    }

    @Test
    fun `tells of no rain that is only possible`() {
        assertEquals(emptyList<WetSpell>(), sameHours(code = 0, chance = 90).wetSpellsAfter(SAMPLE_TIME))
        assertEquals(emptyList<WetSpell>(), sameHours(code = 3, chance = 90).wetSpellsAfter(SAMPLE_TIME))
    }

    @Test
    fun `leaves out hours the model has no weather for`() {
        val json = JSONObject(sample("forecast.json"))
        val temperatures = json.getJSONObject("hourly").getJSONArray("temperature_2m")
        temperatures.put(temperatures.length() - 1, JSONObject.NULL)
        val all = weather.hoursFrom(SAMPLE_TIME, 1000)
        assertEquals(all.dropLast(1), OpenMeteo.parseForecast(json.toString()).hoursFrom(SAMPLE_TIME, 1000))
    }

    @Test
    fun `reads a forecast an older version of the app fetched`() {
        val json = JSONObject(sample("forecast.json"))
        json.remove("hourly")
        json.getJSONObject("current").apply {
            remove("precipitation")
            remove("cloud_cover")
        }
        val old = OpenMeteo.parseForecast(json.toString())
        assertEquals(Condition.CLOUDY, old.condition)
        assertEquals(emptyList<Hour>(), old.hoursFrom(SAMPLE_TIME, 6))
    }

    @Test
    fun `an old forecast moves on with the date until it runs out`() {
        val lastDay = weather.daysFrom(Instant.parse("2027-01-08T04:59:00Z"), 3)
        assertEquals(listOf(LocalDate.of(2027, 1, 7)), lastDay.map(Day::date))
        assertEquals(emptyList<Day>(), weather.daysFrom(Instant.parse("2027-01-08T05:00:00Z"), 3))
    }

    @Test
    fun `asks with a rounded position and a decimal point in every language`() {
        val language = Locale.getDefault()
        Locale.setDefault(Locale.GERMANY)
        try {
            val url = OpenMeteo.forecastUrl(NEW_YORK)
            assertTrue(url, "latitude=40.714&longitude=-74.006&" in url)
        } finally {
            Locale.setDefault(language)
        }
    }

    @Test
    fun `refuses an answer with an unknown time zone`() {
        val json = sample("forecast.json").replace("America/New_York", "Mars/Olympus")
        assertThrows(JSONException::class.java) { OpenMeteo.parseForecast(json) }
    }

    @Test
    fun `shows no rain or storm while nothing falls`() {
        fun now(
            precipitation: Double,
            clouds: Int,
        ): Condition {
            val json = JSONObject(sample("forecast.json"))
            val current = json.getJSONObject("current")
            current.put("weather_code", 95).put("precipitation", precipitation).put("cloud_cover", clouds)
            return OpenMeteo.parseForecast(json.toString()).condition
        }
        assertEquals(Condition.THUNDERSTORM, now(0.4, 100))
        assertEquals(Condition.CLOUDY, now(0.0, 90))
        assertEquals(Condition.PARTLY_CLOUDY, now(0.0, 40))
        assertEquals(Condition.CLEAR, now(0.0, 10))
    }

    @Test
    fun `knows every weather code Open-Meteo sends`() {
        val codes =
            mapOf(
                Condition.CLEAR to listOf(0, 1),
                Condition.PARTLY_CLOUDY to listOf(2),
                Condition.CLOUDY to listOf(3),
                Condition.FOG to listOf(45, 48),
                Condition.LIGHT_RAIN to listOf(51, 53, 55, 56, 57, 61, 66, 80),
                Condition.RAIN to listOf(63, 65, 67, 81, 82),
                Condition.SNOW to listOf(71, 73, 75, 77, 85, 86),
                Condition.THUNDERSTORM to listOf(95, 96, 99),
            )
        for ((condition, sent) in codes) sent.forEach { assertEquals("code $it", condition, Condition.of(it)) }
    }

    @Test
    fun `names cities so that the same name can be told apart`() {
        val cities = OpenMeteo.parseCities(sample("cities.json"))
        assertEquals("London, United Kingdom", cities[0].place.name)
        assertEquals("London, England, United Kingdom", cities[0].fullName)
        assertEquals("London, Ontario, Canada", cities[1].fullName)
        assertEquals("London, Canada", cities[1].place.name)
        assertEquals("London, OH", cities[2].place.name)
        assertEquals(emptyList<City>(), OpenMeteo.parseCities("""{"generationtime_ms":0.5}"""))
    }

    @Test
    fun `leaves out a sun that doesn't rise`() {
        val json = JSONObject(sample("forecast.json"))
        json.getJSONObject("daily").getJSONArray("sunrise").put(0, "1970-01-01T00:00")
        json.getJSONObject("daily").getJSONArray("sunset").put(0, JSONObject.NULL)
        val today = OpenMeteo.parseForecast(json.toString()).daysFrom(SAMPLE_TIME, 1).single()
        assertEquals(null to null, today.sunrise to today.sunset)
    }

    private companion object {
        val SAMPLE_OCTOBER: Instant = Instant.parse("2026-10-31T13:00:00Z")
        val SUNRISE: LocalTime = LocalTime.of(7, 17)
        val SUNSET: LocalTime = LocalTime.of(16, 33)
    }
}
