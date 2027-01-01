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

    private val newYork = Spot(40.71, -74.01)
    private val newark = Spot(40.74, -74.17)
    private val london = Spot(51.51, -0.13)
    private val openSea = Spot(38.0, -65.0)

    @Before
    fun setUp() {
        shadowOf(context).grantPermissions(ACCESS_COARSE_LOCATION)
        manager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
    }

    private fun locationAt(
        spot: Spot,
        provider: String,
    ) = Location(provider).apply {
        latitude = spot.latitude
        longitude = spot.longitude
        time = System.currentTimeMillis()
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
    }

    /** What the app settles on, when the Wi-Fi networks and GPS say these. */
    private fun find(
        guess: Spot?,
        gps: Spot?,
        margin: Float = 0f,
        age: Duration = Duration.ZERO,
        isAsking: Boolean = false,
    ): Spot? {
        gpsAsked = 0
        manager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, guess != null)
        if (guess != null) {
            val location = locationAt(guess, LocationManager.NETWORK_PROVIDER)
            location.accuracy = margin
            location.elapsedRealtimeNanos -= age.toNanos()
            manager.simulateLocation(location)
        }
        val get = { _: String -> """{"city":"Somewhere","countryName":"Nowhere","countryCode":"XX"}""" }
        val askGps = { _: PhoneLocation ->
            gpsAsked++
            gps?.let { locationAt(it, LocationManager.GPS_PROVIDER) }
        }
        return PhoneLocation(context, get, askGps).find(isAsking)?.spot
    }

    /** As if GPS had found the phone just long enough ago for it to be some towns away now. */
    private fun letTimePass() {
        val store = WeatherStore(context)
        store.sureSpot = store.sureSpot!!.copy(at = Instant.now() - Duration.ofMinutes(11))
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
        val trenton = Spot(40.22, -74.76)
        val philadelphia = Spot(39.95, -75.17)
        find(guess = newYork, gps = newYork)
        letTimePass()
        assertEquals(trenton, find(guess = trenton, gps = null))
        assertEquals("near there, but not near New York", newYork, find(guess = philadelphia, gps = null))
        assertEquals(1, gpsAsked)
    }

    @Test
    fun `believes what GPS just said rather than a guess some towns away`() {
        val trenton = Spot(40.22, -74.76)
        val store = WeatherStore(context)
        store.followPhone()
        store.savePhonePlace(Place("Trenton, NJ", trenton.latitude, trenton.longitude))
        store.sureSpot = SureSpot(newYork, Instant.now() - Duration.ofMinutes(9))
        assertEquals("the last place", newYork, find(guess = null, gps = null))
        assertEquals("networks that have moved", newYork, find(guess = trenton, gps = null))
        assertEquals("the same city", newark, find(guess = newark, gps = null))
        letTimePass()
        assertEquals("time enough to get there", trenton, find(guess = trenton, gps = null))
    }

    @Test
    fun `asks GPS when the guess is rough or old, or when the person asks`() {
        find(guess = newYork, gps = newYork)
        assertEquals(newark, find(guess = newark, gps = null, margin = 900f))
        assertEquals("good enough", 0, gpsAsked)
        assertEquals("rough", newark, find(guess = newYork, gps = newark, margin = 1_100f))
        assertEquals("old", newYork, find(guess = newark, gps = newYork, age = Duration.ofMinutes(1)))
        assertEquals("asked", newark, find(guess = newYork, gps = newark, isAsking = true))
        assertEquals("GPS sees nothing", newYork, find(guess = newYork, gps = null, isAsking = true))
        assertEquals(1, gpsAsked)
    }

    @Test
    fun `believes a good guess of now rather than where GPS was long ago`() {
        shadowOf(context).grantPermissions(ACCESS_FINE_LOCATION)
        manager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        val gps = locationAt(Spot(40.71, -73.6), LocationManager.GPS_PROVIDER)
        gps.elapsedRealtimeNanos -= Duration.ofMinutes(40).toNanos()
        manager.setLastKnownLocation(LocationManager.GPS_PROVIDER, gps)
        manager.simulateLocation(locationAt(newYork, LocationManager.NETWORK_PROVIDER))
        val get = { _: String -> """{"city":"Somewhere","countryName":"Nowhere","countryCode":"XX"}""" }
        val indoors = PhoneLocation(context, get) { it.locationFromGps(wait = Duration.ofMillis(50)) }
        assertEquals(newYork, indoors.find(isAsking = true)?.spot)
    }

    @Test
    fun `stays at the last place when a rough guess says nothing new`() {
        val trenton = Spot(40.22, -74.76)
        val store = WeatherStore(context)
        store.followPhone()
        find(guess = newYork, gps = newYork)
        assertEquals("where GPS was sure", newYork, find(guess = newark, gps = null, margin = 20_000f))
        store.savePhonePlace(Place("New York, NY", newYork.latitude, newYork.longitude))
        assertNull("the last place", find(guess = newark, gps = null, margin = 20_000f))
        letTimePass()
        assertEquals("surely elsewhere", trenton, find(guess = trenton, gps = null, margin = 20_000f))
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
        val trenton = Spot(40.22, -74.76)
        val store = WeatherStore(context)
        store.followPhone()
        find(guess = newYork, gps = newYork)
        letTimePass()
        assertEquals(trenton, find(guess = trenton, gps = null))
        store.savePhonePlace(Place("Trenton, NJ", trenton.latitude, trenton.longitude))
        assertNull("nothing newer", find(guess = null, gps = null))
        assertNull("networks that have moved", find(guess = london, gps = null))
        store.savePhonePlace(Place("London, United Kingdom", london.latitude, london.longitude))
        assertEquals(newYork, find(guess = null, gps = null))
        store.savePhonePlace(Place("New York, NY", newYork.latitude, newYork.longitude))
        store.sureSpot = SureSpot(newark, Instant.now().plusMillis(1))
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
        store.sureSpot = SureSpot(newYork, hoursAgo(30))
        lastKnown(hoursAgo = 40)
        assertEquals("older", newYork, find(guess = null, gps = null))
        lastKnown(hoursAgo = 20)
        assertEquals(london, find(guess = newYork, gps = null))
        store.sureSpot = SureSpot(newYork, hoursAgo(-30))
        assertEquals("saved while the clock was wrong", london, find(guess = null, gps = null))
        lastKnown(hoursAgo = -30)
        find(guess = null, gps = null)
        assertFalse("never in the future", store.sureSpot!!.at > Instant.now())
        assertEquals(london, find(guess = null, gps = null))
    }

    @Test
    fun `asks GPS again after hours, because the networks of a ship can agree with a port it left`() {
        val store = WeatherStore(context)
        store.sureSpot = SureSpot(newYork, Instant.now() - Duration.ofHours(4))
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
            at: Spot,
        ) = Address(Locale.ENGLISH).apply {
            locality = name
            countryName = "Portugal"
            countryCode = "PT"
            latitude = at.latitude
            longitude = at.longitude
        }
        // The coast runs from north to south, 40 km east of the ship.
        val ship = Spot(40.0, -9.47)
        val coast = -9.0
        val north = town("North", Spot(40.4, coast))
        val near = town("Near", Spot(40.05, coast))
        val name =
            closestTown(ship) {
                if (it.longitude < coast) emptyList() else listOf(if (it.latitude > 40.2) north else near)
            }
        assertEquals(PlaceName("Near, Portugal", "PT"), name)
        var answers = 0
        val withFailures =
            closestTown(ship) { spot ->
                if (answers++ % 2 == 0) null else listOfNotNull(near.takeIf { spot.longitude > coast })
            }
        assertEquals("some answers fail", PlaceName("Near, Portugal", "PT"), withFailures)
        val inland = town("Inland", Spot(40.0, -8.4))
        assertNull(
            "91 km away",
            closestTown(ship) { spot -> listOfNotNull(inland.takeIf { spot.longitude > coast }) },
        )
        var asked = 0
        val farthest = mutableListOf<Float>()
        assertNull(
            "far out",
            closestTown(ship) {
                farthest += ship.metersTo(it)
                emptyList()
            },
        )
        assertEquals("50 miles", 80_000f, farthest.max(), 500f)
        assertNull(
            "offline",
            closestTown(ship) {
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
        assertEquals(Place("At sea", openSea.latitude, openSea.longitude), place)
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
        assertEquals(newYork, place?.spot)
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
        store.savePhonePlace(Place("New York, NY", newYork.latitude, newYork.longitude))
        GpsListener.start(context)

        fun hear(spot: Spot) {
            manager.simulateLocation(locationAt(spot, LocationManager.GPS_PROVIDER))
            shadowOf(Looper.getMainLooper()).idle()
        }
        val old = locationAt(london, LocationManager.GPS_PROVIDER)
        old.elapsedRealtimeNanos -= Duration.ofDays(3).toNanos()
        assertFalse("from days ago", PhoneLocation(context).believe(old))
        assertEquals(newYork, store.sureSpot?.spot)
        hear(newark)
        assertEquals(newark, store.sureSpot?.spot)
        assertEquals("near enough for the next turn", 0, jobs.allPendingJobs.size)
        // More than it takes until the next one is wanted.
        ShadowSystemClock.advanceBy(Duration.ofMinutes(11))
        hear(Spot(40.71, -73.7))
        assertEquals("too far for the same weather", 1, jobs.allPendingJobs.size)
        jobs.cancelAll()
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
