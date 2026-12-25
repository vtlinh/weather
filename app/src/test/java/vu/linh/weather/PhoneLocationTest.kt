package vu.linh.weather

import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.time.Instant
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
class PhoneLocationTest {
    private val context = RuntimeEnvironment.getApplication()
    private val manager = shadowOf(context.getSystemService(LocationManager::class.java))
    private var now = Instant.parse("2026-12-23T14:00:00Z")
    private var gpsAsked = 0

    private val newYork = 40.71 to -74.01
    private val newark = 40.74 to -74.17
    private val london = 51.51 to -0.13
    private val openSea = 38.0 to -65.0

    @Before
    fun setUp() {
        shadowOf(context).grantPermissions(ACCESS_COARSE_LOCATION)
        manager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
    }

    private fun locationAt(
        spot: Pair<Double, Double>,
        provider: String,
    ) = Location(provider).apply {
        latitude = spot.first
        longitude = spot.second
        time = System.currentTimeMillis()
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
    }

    /** The latitude and longitude that the app settles on, when the Wi-Fi networks and GPS say these. */
    private fun find(
        guess: Pair<Double, Double>,
        gps: Pair<Double, Double>?,
        after: Duration = Duration.ofHours(1),
    ): Pair<Double, Double>? {
        now += after
        gpsAsked = 0
        manager.simulateLocation(locationAt(guess, LocationManager.NETWORK_PROVIDER))
        val get = { _: String -> """{"city":"Somewhere","countryName":"Nowhere","countryCode":"XX"}""" }
        val askGps = { _: PhoneLocation ->
            gpsAsked++
            gps?.let { locationAt(it, LocationManager.GPS_PROVIDER) }
        }
        return PhoneLocation(context, get, { now }, askGps).find()?.let { it.latitude to it.longitude }
    }

    @Test
    fun `believes GPS rather than Wi-Fi networks that have moved`() {
        assertEquals("until GPS says otherwise", london, find(guess = london, gps = null))
        assertEquals(newYork, find(guess = london, gps = newYork))
        assertEquals(newark, find(guess = london, gps = newark))
    }

    @Test
    fun `asks GPS only until it has confirmed where the phone is`() {
        assertEquals(newYork, find(guess = newYork, gps = newYork))
        assertEquals(1, gpsAsked)
        assertEquals(newark, find(guess = newark, gps = null))
        assertEquals("near there", 0, gpsAsked)
    }

    @Test
    fun `believes in a flight, but not in one that is too fast`() {
        find(guess = newYork, gps = newYork)
        assertEquals("5600 km in an hour", newYork, find(guess = london, gps = null))
        val later = find(guess = london, gps = null, after = Duration.ofDays(1))
        assertEquals("the networks still say so", newYork, later)
        assertEquals("unless GPS does, too", london, find(guess = london, gps = london))
        assertEquals(newYork, find(guess = newYork, gps = null, after = Duration.ofHours(8)))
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

    @Test
    fun `shows the weather out at sea`() {
        val gps = locationAt(openSea, LocationManager.GPS_PROVIDER)
        manager.simulateLocation(locationAt(london, LocationManager.NETWORK_PROVIDER))
        val get = { _: String -> """{"city":"","locality":"","countryName":"","countryCode":""}""" }
        val place = PhoneLocation(context, get, { now }, { gps }).find()
        assertEquals(Place("At sea", openSea.first, openSea.second), place)
    }

    @Test
    fun `waits for GPS, and then turns it off`() {
        manager.simulateLocation(locationAt(london, LocationManager.NETWORK_PROVIDER))
        manager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val satellites =
            thread {
                while (manager.getLocationRequests(LocationManager.GPS_PROVIDER).isEmpty()) Thread.sleep(10)
                manager.simulateLocation(locationAt(newYork, LocationManager.GPS_PROVIDER))
            }
        val place = PhoneLocation(context, { """{"city":"New York"}""" }).find()
        satellites.join()
        assertEquals(newYork, place?.let { it.latitude to it.longitude })
        assertEquals(0, manager.getLocationRequests(LocationManager.GPS_PROVIDER).size)
    }
}
