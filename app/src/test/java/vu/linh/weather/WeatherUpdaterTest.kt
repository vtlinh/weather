package vu.linh.weather

import android.Manifest.permission.ACCESS_NETWORK_STATE
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.appwidget.AppWidgetManager
import android.content.pm.PackageManager
import android.view.View
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.util.ReflectionHelpers
import java.io.IOException
import java.time.Duration
import java.time.Instant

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
    fun `drops an answer for a favorite that was removed meanwhile`() {
        store.pickCity(NEW_YORK)
        store.saveFavorite("Paris", City(Place("Paris, France", 48.85, 2.35), "Paris, France"))
        val id = store.favorites.single().id
        val refreshed =
            WeatherUpdater.refresh(context) {
                if ("latitude=48.85" in it && store.favorites.isNotEmpty()) store.removeFavorite(id)
                sample("forecast.json")
            }
        assertFalse(refreshed)
        assertNull(store.forecastOf(id))
    }

    private fun jobs() = context.getSystemService(JobScheduler::class.java).allPendingJobs

    @Test
    fun `fetches only with a network`() {
        RefreshJob.start(context)
        RefreshJob.start(context)
        assertEquals(listOf(Duration.ofHours(1).toMillis()), jobs().filter { it.isPeriodic }.map { it.intervalMillis })
        // Once right away, and the repeating one.
        assertEquals(listOf(true, true), jobs().map { it.requiredNetwork != null })
        RefreshJob.stop(context)
        assertEquals(emptyList<JobInfo>(), jobs())
    }

    @Test
    fun `may schedule a job that needs a network, which Android 14 and later refuse without this permission`() {
        val app = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        assertTrue(ACCESS_NETWORK_STATE in app.requestedPermissions.orEmpty())
    }

    @Test
    fun `also fetches the favorites, and forgets the weather of one that moves`() {
        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        store.saveFavorite("Home", City(Place("Paris, France", 48.85, 2.35), "Paris, France"))
        val home = store.favorites.single().id
        val asked = mutableListOf<String>()
        val refreshed =
            WeatherUpdater.refresh(context) { url ->
                asked += url
                sample("forecast.json")
            }
        assertTrue(refreshed)
        assertTrue("at the address itself", asked.any { "latitude=48.850&longitude=2.350" in it })
        assertEquals("New York, NY", store.forecast?.placeName)
        assertEquals("Paris, France", store.forecastOf(home)?.placeName)
        assertFalse(store.isRefreshDue())
        assertTrue("once the clock is set back", store.isRefreshDue(now = Instant.now() - Duration.ofHours(3)))
        store.saveFavorite("My home", store.favorites.single().city, home)
        assertNotNull("only another name", store.forecastOf(home))
        store.saveFavorite("Home", City(Place("Albany, NY", 42.65, -73.75), "Albany, NY"), home)
        assertNull(store.forecastOf(home))
        assertTrue(store.isRefreshDue())
    }

    @Test
    fun `shows the favorite's saved weather at once when it no longer follows the phone, also offline`() {
        store.followPhone()
        store.savePhonePlace(Place("Paris, France", 48.85, 2.35))
        store.saveForecast(FetchedForecast("Paris, France", sample("forecast.json"), SAMPLE_TIME, Condition.SNOW, "[]"))
        store.saveFavorite("Home", City(NEW_YORK, NEW_YORK.name))
        val home = store.favorites.single().id
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), SAMPLE_TIME), home)
        val warnings = WeatherGov.parseWarnings(sample("us_warnings.json"))
        store.saveWarnings(NEW_YORK, warnings, home)
        store.stopFollowingPhone()
        assertFalse(WeatherUpdater.refresh(context) { throw IOException("offline") })
        assertEquals("Home", store.shownForecast?.placeName)
        assertEquals("nothing of Paris is left", store.forecastOf(home), store.forecast)
        assertEquals(store.warnings(home), store.warnings())
        assertTrue(store.warnings().isNotEmpty())
    }

    @Test
    fun `asks only once for a favorite that is the main place, too`() {
        store.saveFavorite("Home", City(NEW_YORK, NEW_YORK.name))
        val asked = mutableListOf<String>()
        assertTrue(
            WeatherUpdater.refresh(context) { url ->
                asked += url
                sample("forecast.json")
            },
        )
        assertEquals("$asked", asked.distinct(), asked)
        assertNotNull(store.forecast)
        assertEquals(store.forecast, store.forecastOf(store.favorites.single().id))
    }

    @Test
    fun `the widget says what it loads, but only while it does`() {
        store.saveFavorite("Home", City(NEW_YORK, NEW_YORK.name))
        val manager = shadowOf(AppWidgetManager.getInstance(context))
        val id = manager.createWidget(WeatherWidget::class.java, R.layout.widget)
        RefreshJob.stop(context)

        fun message() = manager.getViewFor(id).findViewById<TextView>(R.id.message)
        assertEquals("No weather yet", message().text.toString())
        val seen = mutableListOf<String>()
        WeatherUpdater.refresh(context) {
            seen += message().text.toString()
            // As a tap on the widget does.
            WeatherWidget.redrawAll(context)
            seen += message().text.toString()
            throw IOException("offline")
        }
        assertEquals(setOf("Loading weather information for Home"), seen.toSet())
        assertEquals("No weather yet", message().text.toString())
        store.saveFavorite("Work", City(Place("Paris, France", 48.85, 2.35), "Paris, France"))
        val isThereForParis = mutableListOf<Boolean>()
        WeatherUpdater.refresh(context) {
            if ("latitude=48.85" in it) isThereForParis += message().visibility == View.GONE
            sampleFromToday()
        }
        assertEquals("doesn't wait for the other place", setOf(true), isThereForParis.toSet())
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
        RefreshJob.stop(context)
        store.pickCity(NEW_YORK)
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), Instant.now() - Duration.ofHours(1)))
        RefreshJob.start(context)
        context.getSystemService(JobScheduler::class.java).cancel(jobs().single { !it.isPeriodic }.id)
        store.refreshEvery = Duration.ofHours(2)
        RefreshJob.reschedule(context)
        assertEquals("not due yet", listOf(true), jobs().map { it.isPeriodic })
        store.refreshEvery = Duration.ofMinutes(15)
        RefreshJob.reschedule(context)
        assertEquals("due", 1, jobs().count { !it.isPeriodic })
    }

    @Test
    fun `tries again when only a favorite's weather is missing`() {
        store.followPhone()
        store.savePhonePlace(NEW_YORK)
        store.saveFavorite("Home", City(Place("Paris, France", 48.85, 2.35), "Paris, France"))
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
        assertFalse(WeatherUpdater.followPhone(context, { sample("forecast.json") }))
    }

    @Test
    fun `fetches again only when the phone is somewhere else`() {
        val asked = mutableListOf<String>()
        val get = { url: String -> sample("forecast.json").also { asked += url } }
        val paris = Place("Paris, France", 48.85, 2.35)

        fun follow(place: Place?): Boolean {
            asked.clear()
            return WeatherUpdater.followPhone(context, get) { place }
        }
        assertTrue("a city is chosen", WeatherUpdater.followPhone(context, get) { throw AssertionError("looked") })
        store.followPhone()
        assertFalse("not found yet", follow(null))
        assertTrue(follow(paris))
        assertEquals(paris.name, store.forecast?.placeName)
        assertTrue(follow(paris.copy(latitude = 48.851)))
        assertTrue("not found this time", follow(null))
        assertEquals(emptyList<String>(), asked)
        assertTrue(follow(NEW_YORK))
        assertEquals(NEW_YORK.name, store.forecast?.placeName)
        assertFalse("offline there", WeatherUpdater.followPhone(context, { throw IOException("offline") }) { paris })
        assertEquals("the last one with its weather", NEW_YORK, store.place)
        assertEquals(NEW_YORK.name, store.forecast?.placeName)
    }

    @Test
    fun `drops where the phone is once the person has picked a city`() {
        store.followPhone()
        val get = { url: String -> throw AssertionError("asked for $url") }
        assertTrue(
            WeatherUpdater.followPhone(context, get) {
                store.pickCity(NEW_YORK)
                Place("Paris, France", 48.85, 2.35)
            },
        )
        assertEquals(NEW_YORK, store.place)
    }

    @Test
    fun `a repeating job that is stopped keeps its turns, and leaves trying again to another`() {
        RefreshJob.start(context)
        val scheduler = context.getSystemService(JobScheduler::class.java)
        val repeating = jobs().single { it.isPeriodic }
        val once = jobs().single { !it.isPeriodic }
        scheduler.cancel(once.id)
        val service = Robolectric.setupService(RefreshJob::class.java)

        fun stop(
            job: JobInfo,
            reason: Int = JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY,
        ): Boolean {
            val parameters = Shadow.newInstanceOf(JobParameters::class.java)
            ReflectionHelpers.setField(parameters, "jobId", job.id)
            ReflectionHelpers.setField(parameters, "mStopReason", reason)
            return service.onStopJob(parameters)
        }
        assertFalse(stop(repeating))
        assertNotNull(scheduler.getPendingJob(once.id))
        assertTrue(stop(once))
        scheduler.cancel(once.id)
        RefreshJob.startAsked(context)
        val asked = jobs().single { it.isExpedited }
        assertFalse("tapped again", stop(asked, JobParameters.STOP_REASON_CANCELLED_BY_APP))
        assertNull(scheduler.getPendingJob(once.id))
        assertFalse("nobody waits for it anymore", stop(asked))
        assertNotNull(scheduler.getPendingJob(once.id))
        RefreshJob.stop(context)
        assertFalse("no widget is left", stop(repeating))
        assertEquals(emptyList<JobInfo>(), jobs())
    }

    @Test
    fun `refreshes at the hour when the repeating job is overdue`() {
        val now = Instant.now()

        fun jobsAt(time: Instant): Int {
            RefreshJob.stop(context)
            RefreshJob.startIfOverdue(context, time)
            return jobs().size
        }
        assertEquals("no place", 0, jobsAt(now))
        store.pickCity(NEW_YORK)
        assertEquals("no weather", 1, jobsAt(now))
        store.saveForecast(FetchedForecast(NEW_YORK.name, sample("forecast.json"), now))
        assertEquals(0, jobsAt(now + Duration.ofMinutes(70)))
        assertEquals(1, jobsAt(now + Duration.ofMinutes(80)))
        store.refreshEvery = Duration.ofHours(24)
        assertEquals(0, jobsAt(now + Duration.ofMinutes(80)))
    }
}
