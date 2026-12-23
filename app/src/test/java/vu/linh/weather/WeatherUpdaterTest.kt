package vu.linh.weather

import android.app.job.JobInfo
import android.app.job.JobScheduler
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

    @Test
    fun `starting twice keeps one repeating job`() {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        RefreshJob.start(context)
        RefreshJob.start(context)
        assertEquals(1, scheduler.allPendingJobs.count { it.isPeriodic })
        RefreshJob.stop(context)
        assertEquals(emptyList<JobInfo>(), scheduler.allPendingJobs)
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
    fun `finds an address as a city when the phone knows none`() {
        val found = findAddress(context, "London") { sample("cities.json") }
        assertEquals("London, United Kingdom", found.first().place.name)
    }

    @Test
    fun `a new refresh interval replaces the running one, and starts nothing without a widget`() {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        store.refreshEvery = Duration.ofMinutes(15)
        RefreshJob.reschedule(context)
        assertEquals(emptyList<JobInfo>(), scheduler.allPendingJobs)
        RefreshJob.start(context)
        store.refreshEvery = Duration.ofHours(24)
        RefreshJob.reschedule(context)
        val intervals = scheduler.allPendingJobs.filter { it.isPeriodic }.map { it.intervalMillis }
        assertEquals("still redraws every hour", listOf(Duration.ofHours(1).toMillis()), intervals)
    }

    @Test
    fun `fetches as often as chosen, and at every run when that is every hour or sooner`() {
        assertTrue("nothing fetched yet", RefreshJob.isDue(store, SAMPLE_TIME))
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        assertTrue(RefreshJob.isDue(store, SAMPLE_TIME.plus(Duration.ofMinutes(5))))
        store.refreshEvery = Duration.ofHours(8)
        assertFalse(RefreshJob.isDue(store, SAMPLE_TIME.plus(Duration.ofHours(7))))
        assertTrue(RefreshJob.isDue(store, SAMPLE_TIME.plus(Duration.ofMinutes(7 * 60 + 45))))
    }

    @Test
    fun `tries again for home's weather when only that is missing`() {
        store.refreshEvery = Duration.ofHours(24)
        store.home = Place("Paris, France", 48.85, 2.35)
        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME))
        val nextRun = SAMPLE_TIME.plus(Duration.ofHours(1))
        assertTrue(RefreshJob.isDue(store, nextRun))
        store.saveHomeForecast(FetchedForecast("Paris, France", sample("forecast.json"), SAMPLE_TIME))
        assertFalse(RefreshJob.isDue(store, nextRun))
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
