package vu.linh.weather

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.app.job.JobScheduler
import android.location.Address
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
class PhoneLocationTest {
    private val context = RuntimeEnvironment.getApplication()
    private val manager = shadowOf(context.getSystemService(LocationManager::class.java))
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
        guess: Pair<Double, Double>?,
        gps: Pair<Double, Double>?,
    ): Pair<Double, Double>? {
        gpsAsked = 0
        manager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, guess != null)
        if (guess != null) manager.simulateLocation(locationAt(guess, LocationManager.NETWORK_PROVIDER))
        val get = { _: String -> """{"city":"Somewhere","countryName":"Nowhere","countryCode":"XX"}""" }
        val askGps = { _: PhoneLocation ->
            gpsAsked++
            gps?.let { locationAt(it, LocationManager.GPS_PROVIDER) }
        }
        return PhoneLocation(context, get, askGps).find()?.let { it.latitude to it.longitude }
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
    fun `asks GPS again far from where it last was sure, however small the steps`() {
        val trenton = 40.22 to -74.76
        val philadelphia = 39.95 to -75.17
        find(guess = newYork, gps = newYork)
        assertEquals(trenton, find(guess = trenton, gps = null))
        assertEquals("near there, but not near New York", newYork, find(guess = philadelphia, gps = null))
        assertEquals(1, gpsAsked)
    }

    @Test
    fun `stays where GPS last was sure while it sees nothing`() {
        find(guess = newYork, gps = newYork)
        assertEquals(newYork, find(guess = london, gps = null))
        assertEquals("nor any network", newYork, find(guess = null, gps = null))
        assertEquals(london, find(guess = london, gps = london))
        assertEquals(london, find(guess = newYork, gps = null))
    }

    @Test
    fun `keeps the last place while it is near where GPS was sure, and leaves one that is far`() {
        val trenton = 40.22 to -74.76
        val store = WeatherStore(context)
        store.followPhone()
        find(guess = newYork, gps = newYork)
        assertEquals(trenton, find(guess = trenton, gps = null))
        store.savePhonePlace(Place("Trenton, NJ", trenton.first, trenton.second))
        assertNull("nothing newer", find(guess = null, gps = null))
        assertNull("networks that have moved", find(guess = london, gps = null))
        store.savePhonePlace(Place("London, United Kingdom", london.first, london.second))
        assertEquals("as an older version saved it", newYork, find(guess = london, gps = null))
        assertEquals(newYork, find(guess = null, gps = null))
        store.savePhonePlace(Place("New York, NY", newYork.first, newYork.second))
        store.sureSpot = SureSpot(Spot(newark.first, newark.second), Instant.now().plusMillis(1))
        assertEquals("newer, however near", newark, find(guess = null, gps = null))
    }

    @Test
    fun `goes by the latest that GPS said to any app, however long ago`() {
        shadowOf(context).grantPermissions(ACCESS_FINE_LOCATION)
        manager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val store = WeatherStore(context)

        fun hoursAgo(hours: Long) = Instant.now() - Duration.ofHours(hours)

        fun lastKnown(hoursAgo: Long) {
            val location = locationAt(london, LocationManager.GPS_PROVIDER)
            location.elapsedRealtimeNanos -= Duration.ofHours(hoursAgo).toNanos()
            manager.setLastKnownLocation(LocationManager.GPS_PROVIDER, location)
        }
        store.sureSpot = SureSpot(Spot(newYork.first, newYork.second), hoursAgo(30))
        lastKnown(hoursAgo = 40)
        assertEquals("older", newYork, find(guess = null, gps = null))
        lastKnown(hoursAgo = 20)
        assertEquals(london, find(guess = newYork, gps = null))
        store.sureSpot = SureSpot(Spot(newYork.first, newYork.second), hoursAgo(-30))
        assertEquals("saved while the clock was wrong", london, find(guess = null, gps = null))
        lastKnown(hoursAgo = -30)
        find(guess = null, gps = null)
        assertFalse("never in the future", store.sureSpot!!.at > Instant.now())
        assertEquals(london, find(guess = null, gps = null))
    }

    @Test
    fun `asks GPS again after hours, because the networks of a ship can agree with a port it left`() {
        val store = WeatherStore(context)
        store.sureSpot = SureSpot(Spot(newYork.first, newYork.second), Instant.now() - Duration.ofHours(4))
        assertEquals(newark, find(guess = newark, gps = null))
        assertEquals(1, gpsAsked)
        assertEquals(newark, find(guess = newark, gps = null))
        assertEquals("not at every turn", 0, gpsAsked)
        store.askedGpsAt = Instant.EPOCH
        find(guess = null, gps = null)
        assertEquals("the app may not have been allowed to ask", Instant.EPOCH, store.askedGpsAt)
        store.askedGpsAt = Instant.now() + Duration.ofDays(300)
        assertEquals(london, find(guess = newark, gps = london))
    }

    @Test
    fun `names the closest town to a position at sea`() {
        fun town(
            name: String,
            at: Pair<Double, Double>,
        ) = Address(Locale.ENGLISH).apply {
            locality = name
            countryName = "Portugal"
            countryCode = "PT"
            latitude = at.first
            longitude = at.second
        }
        // The coast runs from north to south, 40 km east of the ship.
        val ship = 40.0 to -9.47
        val coast = -9.0
        val north = town("North", 40.4 to coast)
        val near = town("Near", 40.05 to coast)
        val name =
            closestTown(ship.first, ship.second) { latitude, longitude ->
                if (longitude < coast) emptyList() else listOf(if (latitude > 40.2) north else near)
            }
        assertEquals(PlaceName("Near, Portugal", "PT"), name)
        var answers = 0
        val withFailures =
            closestTown(ship.first, ship.second) { _, longitude ->
                if (answers++ % 2 == 0) null else listOfNotNull(near.takeIf { longitude > coast })
            }
        assertEquals("some answers fail", PlaceName("Near, Portugal", "PT"), withFailures)
        val inland = town("Inland", 40.0 to -8.4)
        assertNull(
            "91 km away",
            closestTown(ship.first, ship.second) { _, longitude -> listOfNotNull(inland.takeIf { longitude > coast }) },
        )
        var asked = 0
        val farthest = mutableListOf<Float>()
        assertNull(
            "far out",
            closestTown(ship.first, ship.second) { latitude, longitude ->
                farthest += metersBetween(ship.first, ship.second, latitude, longitude)
                emptyList()
            },
        )
        assertEquals("50 miles", 80_000f, farthest.max(), 500f)
        assertNull(
            "offline",
            closestTown(ship.first, ship.second) { _, _ ->
                asked++
                null
            },
        )
        assertEquals("gives up after the first round", 8, asked)
    }

    @Test
    fun `finds a place out at sea, without any networks`() {
        val gps = locationAt(openSea, LocationManager.GPS_PROVIDER)
        manager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, false)
        val get = { _: String -> """{"city":"","locality":"","countryName":"","countryCode":""}""" }
        val place = PhoneLocation(context, get, { gps }).find()
        assertEquals(Place("At sea", openSea.first, openSea.second), place)
    }

    @Test
    fun `waits for GPS, and then turns it off`() {
        manager.simulateLocation(locationAt(london, LocationManager.NETWORK_PROVIDER))
        manager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val satellites =
            thread {
                val giveUpAt = System.nanoTime() + Duration.ofSeconds(20).toNanos()
                val isAsked = { manager.getLocationRequests(LocationManager.GPS_PROVIDER).isNotEmpty() }
                while (!isAsked() && System.nanoTime() < giveUpAt) Thread.sleep(10)
                manager.simulateLocation(locationAt(newYork, LocationManager.GPS_PROVIDER))
            }
        val place = PhoneLocation(context, { """{"city":"New York"}""" }).find()
        satellites.join()
        assertEquals(newYork, place?.let { it.latitude to it.longitude })
        assertEquals(0, manager.getLocationRequests(LocationManager.GPS_PROVIDER).size)
    }

    @Test
    fun `moves on to where GPS found the phone for another app`() {
        shadowOf(context).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_BACKGROUND_LOCATION)
        manager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val jobs = context.getSystemService(JobScheduler::class.java)
        val store = WeatherStore(context)
        store.followPhone()
        find(guess = newYork, gps = newYork)
        store.savePhonePlace(Place("New York, NY", newYork.first, newYork.second))
        GpsListener.start(context)

        fun hear(spot: Pair<Double, Double>) {
            manager.simulateLocation(locationAt(spot, LocationManager.GPS_PROVIDER))
            shadowOf(Looper.getMainLooper()).idle()
        }
        val old = locationAt(london, LocationManager.GPS_PROVIDER)
        old.elapsedRealtimeNanos -= Duration.ofDays(3).toNanos()
        assertFalse("from days ago", PhoneLocation(context).believe(old))
        assertEquals(Spot(newYork.first, newYork.second), store.sureSpot?.spot)
        hear(newark)
        assertEquals(Spot(newark.first, newark.second), store.sureSpot?.spot)
        assertEquals("near enough for the next turn", 0, jobs.allPendingJobs.size)
        // More than it takes until the next one is wanted.
        ShadowSystemClock.advanceBy(Duration.ofMinutes(11))
        hear(london)
        assertEquals(1, jobs.allPendingJobs.size)
        assertEquals(london, find(guess = london, gps = null))
        assertEquals("known already", 0, gpsAsked)

        store.stopFollowingPhone()
        WeatherUpdater.stopLookingForPhone(context)
        GpsListener.start(context)
        assertEquals(0, manager.getLocationRequests(LocationManager.GPS_PROVIDER).size)
    }
}
