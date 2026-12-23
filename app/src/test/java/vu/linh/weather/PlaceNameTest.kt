package vu.linh.weather

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.location.Address
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.IOException
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class PlaceNameTest {
    private val context = RuntimeEnvironment.getApplication()
    private val store = WeatherStore(context)

    @Test
    fun `names the state in the United States and the country elsewhere`() {
        assertEquals("Austin, Texas", placeName("Austin", "Texas", "United States", "US"))
        assertEquals("New York, New York", placeName("New York", "New York", "United States", "US"))
        assertEquals("London, Canada", placeName("London", "Ontario", "Canada", "CA"))
        assertEquals("Singapore", placeName("Singapore", null, "Singapore", "SG"))
        assertNull(placeName(null, "Texas", "United States", "US"))
        assertNull(placeName("Austin", null, "United States", "US"))
        assertNull(placeName("London", "Ontario", "", "CA"))
    }

    @Test
    fun `finds the city in whichever of the phone's answers has it`() {
        assertEquals("London, United Kingdom", placeName(listOf(address(null), address("London"))))
        assertNull(placeName(listOf(address(null))))
        assertNull(placeName(emptyList()))
    }

    @Test
    fun `asks the web when the phone has no name`() {
        phoneIsInLondon()
        val answer = """{"city":"","locality":"London","countryName":"United Kingdom","countryCode":"GB","x":null}"""
        assertTrue(
            WeatherUpdater.refresh(context) { url ->
                if ("bigdatacloud" !in url) return@refresh forecastOnly(url)
                assertTrue(url, "latitude=51.51&longitude=-0.13&localityLanguage=en" in url)
                answer
            },
        )
        assertEquals("London, United Kingdom", store.forecast?.placeName)
    }

    @Test
    fun `keeps the last place rather than one without a name`() {
        phoneIsInLondon()
        assertFalse(WeatherUpdater.refresh(context, ::forecastOnly))
        assertNull(store.place)
        assertNull(BigDataCloud.parsePlaceName("""{"city":null,"locality":"","countryCode":"GB"}"""))
    }

    private fun forecastOnly(url: String): String =
        if ("open-meteo" in url) sample("forecast.json") else throw IOException("offline")

    private fun phoneIsInLondon() {
        shadowOf(context).grantPermissions(ACCESS_COARSE_LOCATION)
        val manager = shadowOf(context.getSystemService(LocationManager::class.java))
        manager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        manager.simulateLocation(
            Location(LocationManager.NETWORK_PROVIDER).apply {
                latitude = LONDON.latitude
                longitude = LONDON.longitude
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            },
        )
        store.followPhone()
    }

    private fun address(city: String?) =
        Address(Locale.UK).apply {
            locality = city
            countryName = "United Kingdom"
            countryCode = "GB"
        }
}
