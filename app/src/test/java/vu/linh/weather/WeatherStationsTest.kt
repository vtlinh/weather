package vu.linh.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.IOException
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class WeatherStationsTest {
    @Test
    fun `reads what the station sees`() {
        val seen =
            mapOf(
                """"wxString":"+TSRA BR","cover":"OVC"""" to Condition.THUNDERSTORM,
                """"wxString":"VCTS","cover":"SCT"""" to Condition.PARTLY_CLOUDY,
                """"wxString":"RA","cover":"OVC"""" to Condition.RAIN,
                """"wxString":"-RA BR","cover":"OVC"""" to Condition.LIGHT_RAIN,
                """"wxString":"-SN"""" to Condition.SNOW,
                """"wxString":"FG"""" to Condition.FOG,
                """"wxString":null,"clouds":[{"cover":"FEW","base":2000},{"cover":"BKN","base":9000}]""" to
                    Condition.CLOUDY,
                """"cover":"CAVOK"""" to Condition.CLEAR,
                """"wxString":null,"cover":null""" to null,
            )
        for ((report, condition) in seen) assertEquals(report, condition, parse(station(report)))
    }

    @Test
    fun `takes the nearest recent report that says something`() {
        val clear = """"cover":"CLR""""
        val rain = """"wxString":"RA""""
        assertEquals(Condition.RAIN, parse(station(clear, latitude = 40.9), station(rain)))
        assertEquals(Condition.CLEAR, parse(station(clear, latitude = 40.9), station(rain, minutesOld = 120)))
        assertEquals(Condition.CLEAR, parse(station(clear, latitude = 40.9), station(""""wxString":null""")))
        assertNull(parse(station(rain, latitude = 41.1)))
        assertNull(WeatherStations.parse("", NEW_YORK, SAMPLE_TIME))
    }

    @Test
    fun `searches as far east and west in the north`() {
        val url = WeatherStations.url(Place("Helsinki, Finland", 60.0, 25.0))
        assertTrue(url, url.endsWith("bbox=59.70,24.40,60.30,25.60"))
    }

    @Test
    fun `a refresh keeps what the station sees, and works without one`() {
        val context = RuntimeEnvironment.getApplication()
        val store = WeatherStore(context)
        store.pickCity(NEW_YORK)
        val report = "[${station(""""wxString":"RA"""", now = Instant.now())}]"
        assertTrue(
            WeatherUpdater.refresh(context) {
                if (it == WeatherStations.url(NEW_YORK)) report else sample("forecast.json")
            },
        )
        assertEquals(Condition.RAIN, store.forecast?.weather?.condition)
        assertTrue(
            WeatherUpdater.refresh(context) {
                if ("aviationweather" in it) throw IOException("offline") else sample("forecast.json")
            },
        )
        assertEquals(Condition.CLOUDY, store.forecast?.weather?.condition)
    }

    private fun parse(vararg stations: String) =
        WeatherStations.parse(stations.joinToString(",", "[", "]"), NEW_YORK, SAMPLE_TIME)

    private fun station(
        report: String,
        latitude: Double = 40.78,
        minutesOld: Long = 20,
        now: Instant = SAMPLE_TIME,
    ) = """{"obsTime":${now.epochSecond - minutesOld * 60},"lat":$latitude,"lon":-73.97,$report}"""
}
