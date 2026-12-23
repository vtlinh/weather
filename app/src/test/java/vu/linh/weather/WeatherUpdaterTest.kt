package vu.linh.weather

import android.Manifest.permission.ACCESS_NETWORK_STATE
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.IOException
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class WeatherUpdaterTest {
    private val context = RuntimeEnvironment.getApplication()
    private val store = WeatherStore(context)

    @Test
    fun `has nothing to do before a place is chosen`() {
        assertTrue(WeatherUpdater.refresh(context) { throw AssertionError("asked for $it") })
        assertNull(store.forecast)
    }

    @Test
    fun `keeps the forecast of the picked city`() {
        store.pickCity(NEW_YORK)
        assertTrue(WeatherUpdater.refresh(context) { sample("forecast.json") })
        assertEquals("New York, NY", store.forecast?.placeName)
        assertEquals(24.6, store.forecast?.weather?.temperature)
    }

    @Test
    fun `keeps the last forecast when a new one can't be fetched or read`() {
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        assertFalse(WeatherUpdater.refresh(context) { throw IOException("offline") })
        assertFalse(WeatherUpdater.refresh(context) { "<html>Sign in to the Wi-Fi</html>" })
        assertEquals(SAMPLE_TIME, store.forecast?.fetchedAt)
    }

    @Test
    fun `forgets the old city's weather when another is picked`() {
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        store.pickCity(NEW_YORK)
        assertNotNull(store.forecast)
        store.pickCity(Place("Paris, France", 48.85, 2.35))
        assertFalse(WeatherUpdater.refresh(context) { throw IOException("offline") })
        assertNull(store.forecast)
    }

    @Test
    fun `drops an answer for a city the person has left meanwhile`() {
        store.pickCity(NEW_YORK)
        val refreshed =
            WeatherUpdater.refresh(context) {
                store.pickCity(Place("Paris, France", 48.85, 2.35))
                sample("forecast.json")
            }
        assertFalse(refreshed)
        assertNull(store.forecast)
    }

    private fun jobs() = context.getSystemService(JobScheduler::class.java).allPendingJobs

    @Test
    fun `fetches only with a network, and moves the widget on without one`() {
        RefreshJob.start(context)
        RefreshJob.start(context)
        val everyHour = Duration.ofHours(1).toMillis()
        assertEquals(listOf(everyHour, everyHour), jobs().filter { it.isPeriodic }.map { it.intervalMillis })
        // Once right away, and the repeating one.
        assertEquals(2, jobs().count { it.requiredNetwork != null })
        RefreshJob.stop(context)
        assertEquals(emptyList<JobInfo>(), jobs())
    }

    @Test
    fun `may schedule a job that needs a network, which Android 14 and later refuse without this permission`() {
        val app = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        assertTrue(ACCESS_NETWORK_STATE in app.requestedPermissions.orEmpty())
    }

    @Test
    fun `also fetches home while the phone is in another country`() {
        store.home = Place("Paris, France", 48.85, 2.35)
        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        assertTrue(WeatherUpdater.refresh(context) { sample("forecast.json") })
        assertEquals("New York, NY", store.forecast?.placeName)
        assertEquals("Paris, France", store.homeForecast?.placeName)
        store.home = Place("Albany, NY", 42.65, -73.75)
        WeatherUpdater.refresh(context) { sample("forecast.json") }
        assertNull(store.homeForecast)
    }

    @Test
    fun `a new refresh interval replaces the running one, and starts nothing without a widget`() {
        store.refreshEvery = Duration.ofMinutes(15)
        RefreshJob.reschedule(context)
        assertEquals(emptyList<JobInfo>(), jobs())
        RefreshJob.start(context)
        store.refreshEvery = Duration.ofHours(24)
        RefreshJob.reschedule(context)
        val fetching = jobs().single { it.isPeriodic && it.requiredNetwork != null }
        assertEquals(Duration.ofHours(24).toMillis(), fetching.intervalMillis)
    }

    @Test
    fun `tries again when only home's weather is missing`() {
        store.home = Place("Paris, France", 48.85, 2.35)
        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        val refreshed =
            WeatherUpdater.refresh(context) {
                if ("latitude=48.85" in it) throw IOException("offline")
                sample("forecast.json")
            }
        assertFalse(refreshed)
        assertNotNull(store.forecast)
    }

    @Test
    fun `an interval that is no longer offered becomes the next shorter one`() {
        store.refreshEvery = Duration.ofHours(3)
        assertEquals(Duration.ofHours(2), store.refreshEvery)
    }

    @Test
    fun `following the phone without permission reports failure`() {
        store.followPhone()
        assertFalse(WeatherUpdater.refresh(context) { sample("forecast.json") })
    }
}
