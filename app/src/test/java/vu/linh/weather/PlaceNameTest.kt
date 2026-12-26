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
        assertEquals("Austin, TX", placeName("Austin", "Texas", "United States", "US"))
        assertEquals("New York, NY", placeName("New York", "New York", "United States", "US"))
        assertEquals("New York, Nueva York", placeName("New York", "Nueva York", "Estados Unidos", "US"))
        assertEquals("London, Canada", placeName("London", "Ontario", "Canada", "CA"))
        assertEquals("Singapore", placeName("Singapore", null, "Singapore", "SG"))
        assertNull(placeName(null, "Texas", "United States", "US"))
        assertNull(placeName("Austin", null, "United States", "US"))
        assertNull(placeName("London", "Ontario", "", "CA"))
    }

    @Test
    fun `finds the city in whichever of the phone's answers has it`() {
        val newYork = PlaceName("New York, NY", "US")
        assertEquals(newYork, placeName(listOf(address(null, "New Jersey"), address("New York", "New York"))))
        assertNull(placeName(listOf(address(null, "New York"))))
        val withoutState = address("New York", "New York").apply { adminArea = null }
        assertEquals(newYork, placeName(listOf(withoutState, address("New York", "New York"))))
        assertNull(placeName(emptyList()))
    }

    @Test
    fun `asks the web when the phone has no name`() {
        phoneIsInNewYork()
        val answer =
            """{"city":null,"locality":"New York","principalSubdivision":"New York","countryCode":"US"}"""
        assertTrue(
            WeatherUpdater.followPhone(context, { url ->
                if ("bigdatacloud" in url) {
                    assertTrue(url, "latitude=40.71&longitude=-74.01&localityLanguage=en" in url)
                    answer
                } else {
                    forecastOnly(url)
                }
            }),
        )
        assertEquals("New York, NY", store.forecast?.placeName)
        assertEquals("US", store.place?.countryCode)
    }

    @Test
    fun `keeps the last place rather than one without a name`() {
        phoneIsInNewYork()
        assertFalse(WeatherUpdater.followPhone(context, ::forecastOnly))
        assertNull(store.place)
        assertNull(BigDataCloud.parsePlaceName("""{"city":null,"locality":"","countryCode":"GB"}""", atSea = "At sea"))
    }

    @Test
    fun `names what has no city`() {
        fun nameOf(answer: String) = BigDataCloud.parsePlaceName(answer, atSea = "At sea")?.text
        assertEquals("At sea", nameOf("""{"city":"","locality":"","countryName":"","countryCode":""}"""))
        val ocean = """{"city":"","locality":"Atlantic Ocean","countryName":"","countryCode":""}"""
        assertEquals("Atlantic Ocean", nameOf(ocean))
        val coast =
            """{"city":"","locality":"","principalSubdivision":"Cornwall","countryName":"United Kingdom",
            "countryCode":"GB"}"""
        assertEquals("Cornwall, United Kingdom", nameOf(coast))
        assertEquals("United Kingdom", nameOf(coast.replace("Cornwall", "")))
    }

    private fun forecastOnly(url: String): String =
        if ("api.open-meteo" in url) sample("forecast.json") else throw IOException("offline")

    private fun phoneIsInNewYork() {
        shadowOf(context).grantPermissions(ACCESS_COARSE_LOCATION)
        val manager = shadowOf(context.getSystemService(LocationManager::class.java))
        manager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        manager.setProviderEnabled(LocationManager.GPS_PROVIDER, false)
        manager.simulateLocation(
            Location(LocationManager.NETWORK_PROVIDER).apply {
                latitude = NEW_YORK.latitude
                longitude = NEW_YORK.longitude
                time = System.currentTimeMillis()
                elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
            },
        )
        store.followPhone()
    }

    private fun address(
        city: String?,
        state: String,
    ) = Address(Locale.US).apply {
        locality = city
        adminArea = state
        countryName = "United States"
        countryCode = "US"
    }

    @Test
    fun `knows the code of a country by its name`() {
        assertEquals("GB", countryCodeOf("United Kingdom"))
        assertEquals("US", countryCodeOf("NY"))
        assertNull(countryCodeOf("Atlantis"))
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMAN)
            assertEquals("in the phone's language", "GB", countryCodeOf("Vereinigtes Königreich"))
            assertEquals("in English, too", "GB", countryCodeOf("United Kingdom"))
        } finally {
            Locale.setDefault(before)
        }
    }
}
