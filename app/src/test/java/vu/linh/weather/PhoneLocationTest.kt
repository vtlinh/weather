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
        shadowOf(context).grantPermissions(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION)
        manager.setProviderEnabled(LocationManager.GPS_PROVIDER, true)
    }

    private fun gpsAt(
        spot: Spot,
        margin: Float = 10f,
        age: Duration = Duration.ZERO,
    ) = Location(LocationManager.GPS_PROVIDER).apply {
        latitude = spot.latitude
        longitude = spot.longitude
        accuracy = margin
        time = System.currentTimeMillis()
        elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - age.toNanos()
    }

    /** What the app settles on when GPS says this. */
    private fun find(gps: Location?): Spot? {
        gpsAsked = 0
        val get = { _: String -> """{"city":"Somewhere","countryName":"Nowhere","countryCode":"XX"}""" }
        val askGps = { _: PhoneLocation ->
            gpsAsked++
            gps
        }
        return PhoneLocation(context, get, askGps).find()?.spot
    }

    /** As if GPS had found the phone this long ago. */
    private fun letPass(time: Duration) {
        val store = WeatherStore(context)
        store.sureSpot = store.sureSpot!!.copy(at = Instant.now() - time)
    }

    @Test
    fun `asks only GPS, and stays where it last found the phone while it sees nothing`() {
        manager.setProviderEnabled(LocationManager.NETWORK_PROVIDER, true)
        manager.simulateLocation(gpsAt(london).apply { provider = LocationManager.NETWORK_PROVIDER })
        assertNull("not by Wi-Fi either", find(gps = null))
        assertEquals(newYork, find(gpsAt(newYork)))
        assertEquals("just found", newYork, find(gpsAt(london)))
        assertEquals(0, gpsAsked)
        letPass(Duration.ofMinutes(1))
        assertEquals(newYork, find(gps = null))
        assertEquals("every time", 1, gpsAsked)
        assertEquals(newark, find(gpsAt(newark)))
    }

    @Test
    fun `believes GPS only when it is sure within a kilometer`() {
        val store = WeatherStore(context)
        assertNull(find(gpsAt(london, margin = 1_001f)))
        assertEquals(newYork, find(gpsAt(newYork, margin = 1_000f)))
        letPass(Duration.ofMinutes(1))
        assertEquals(newYork, find(gpsAt(london, margin = 1_001f)))
        assertEquals("without saying how sure", newYork, find(gpsAt(london).apply { removeAccuracy() }))
        manager.setLastKnownLocation(LocationManager.GPS_PROVIDER, gpsAt(london, margin = 1_001f))
        assertEquals("for another app", newYork, find(gps = null))
        assertFalse(PhoneLocation(context).believe(gpsAt(london, margin = 1_001f)))
        assertEquals(newYork, store.sureSpot?.spot)
    }

    @Test
    fun `needs the precise location`() {
        shadowOf(context).denyPermissions(ACCESS_FINE_LOCATION)
        assertNull(find(gpsAt(newYork)))
        assertEquals(0, gpsAsked)
    }

    @Test
    fun `names the last place again, because it may have got the wrong name`() {
        val store = WeatherStore(context)
        store.followPhone()
        store.savePhonePlace(Place("Trenton, NJ", newYork.latitude, newYork.longitude))
        find(gpsAt(newYork))
        letPass(Duration.ofHours(1))
        val inNewYork = """{"city":"New York","state":"New York","country":"United States","countrycode":"US"}"""
        val get = { _: String -> """{"features":[{"properties":$inNewYork}]}""" }
        assertEquals("New York, NY", PhoneLocation(context, get) { null }.find()?.name)
    }

    @Test
    fun `goes by the latest that GPS said to any app, however long ago`() {
        val store = WeatherStore(context)

        fun hoursAgo(hours: Long) = Instant.now() - Duration.ofHours(hours)

        fun lastKnown(hoursAgo: Long) =
            manager.setLastKnownLocation(
                LocationManager.GPS_PROVIDER,
                gpsAt(london, age = Duration.ofHours(hoursAgo)),
            )
        store.sureSpot = SureSpot(newYork, hoursAgo(30))
        lastKnown(hoursAgo = 40)
        assertEquals("older", newYork, find(gps = null))
        lastKnown(hoursAgo = 20)
        assertEquals(london, find(gps = null))
        store.sureSpot = SureSpot(newYork, hoursAgo(-30))
        assertEquals("saved while the clock was wrong", london, find(gps = null))
        lastKnown(hoursAgo = -30)
        find(gps = null)
        assertFalse("never in the future", store.sureSpot!!.at > Instant.now())
        assertEquals(london, find(gps = null))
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
    fun `finds a place out at sea`() {
        val get = { _: String -> """{"city":"","locality":"","countryName":"","countryCode":""}""" }
        val place = PhoneLocation(context, get) { gpsAt(openSea) }.find()
        assertEquals(Place("At sea", openSea.latitude, openSea.longitude), place)
    }

    @Test
    fun `waits until GPS is sure, and then turns it off`() {
        val satellites =
            thread {
                val giveUpAt = System.nanoTime() + Duration.ofSeconds(20).toNanos()
                val isAsked = { manager.getLocationRequests(LocationManager.GPS_PROVIDER).isNotEmpty() }
                while (!isAsked() && System.nanoTime() < giveUpAt) Thread.sleep(10)
                manager.simulateLocation(gpsAt(london, margin = 5_000f))
                manager.simulateLocation(gpsAt(newYork))
            }
        val place = PhoneLocation(context, { """{"city":"New York"}""" }).find()
        satellites.join()
        assertEquals(newYork, place?.spot)
        assertEquals(0, manager.getLocationRequests(LocationManager.GPS_PROVIDER).size)
    }

    @Test
    fun `moves on to where GPS found the phone for another app`() {
        shadowOf(context).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_BACKGROUND_LOCATION)
        val jobs = context.getSystemService(JobScheduler::class.java)
        val store = WeatherStore(context)
        store.followPhone()
        find(gpsAt(newYork))
        store.savePhonePlace(Place("New York, NY", newYork.latitude, newYork.longitude))
        GpsListener.start(context)

        fun hear(spot: Spot) {
            manager.simulateLocation(gpsAt(spot))
            shadowOf(Looper.getMainLooper()).idle()
        }
        val old = gpsAt(london, age = Duration.ofDays(3))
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
        assertEquals(london, find(gps = null))
        assertEquals("known already", 0, gpsAsked)

        store.stopFollowingPhone()
        WeatherUpdater.stopLookingForPhone(context)
        GpsListener.start(context)
        assertEquals(0, manager.getLocationRequests(LocationManager.GPS_PROVIDER).size)
    }
}
