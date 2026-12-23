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
        store.pickCity(LONDON)
        assertTrue(WeatherUpdater.refresh(context) { sample("forecast.json") })
        assertEquals("London, United Kingdom", store.forecast?.placeName)
        assertEquals(25, store.forecast?.weather?.temperature)
    }

    @Test
    fun `keeps the last forecast when a new one can't be fetched or read`() {
        store.pickCity(LONDON)
        store.saveForecast(LONDON.name, sample("forecast.json"), SAMPLE_TIME)
        assertFalse(WeatherUpdater.refresh(context) { throw IOException("offline") })
        assertFalse(WeatherUpdater.refresh(context) { "<html>Sign in to the Wi-Fi</html>" })
        assertEquals(SAMPLE_TIME, store.forecast?.fetchedAt)
    }

    @Test
    fun `forgets the old city's weather when another is picked`() {
        store.pickCity(LONDON)
        store.saveForecast(LONDON.name, sample("forecast.json"), SAMPLE_TIME)
        store.pickCity(LONDON)
        assertNotNull(store.forecast)
        store.pickCity(Place("Paris, France", 48.85, 2.35))
        assertFalse(WeatherUpdater.refresh(context) { throw IOException("offline") })
        assertNull(store.forecast)
    }

    @Test
    fun `drops an answer for a city the person has left meanwhile`() {
        store.pickCity(LONDON)
        val refreshed =
            WeatherUpdater.refresh(context) {
                store.pickCity(Place("Paris, France", 48.85, 2.35))
                sample("forecast.json")
            }
        assertFalse(refreshed)
        assertNull(store.forecast)
    }

    @Test
    fun `starting twice keeps one hourly job`() {
        val scheduler = context.getSystemService(JobScheduler::class.java)
        RefreshJob.start(context)
        RefreshJob.start(context)
        assertEquals(1, scheduler.allPendingJobs.count { it.isPeriodic })
        RefreshJob.stop(context)
        assertEquals(emptyList<JobInfo>(), scheduler.allPendingJobs)
    }

    @Test
    fun `following the phone without permission reports failure`() {
        store.followPhone()
        assertFalse(WeatherUpdater.refresh(context) { sample("forecast.json") })
    }
}
