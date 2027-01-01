package vu.linh.weather

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.widget.Toast
import java.time.Duration
import java.time.Instant
import kotlin.concurrent.thread

/**
 * Keeps the widgets current: as often as the person wants, and once right away when a widget appears. Fetching waits
 * for a network, and starts as soon as there is one when it is overdue.
 */
class RefreshJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            GpsListener.start(applicationContext)
            if (params.jobId == SEARCH) {
                searchOnly(params)
                return@thread
            }
            // First for the place last known: the search for the phone can take longer than Android lets the job run.
            val refreshed = WeatherUpdater.refresh(applicationContext)
            if (params.jobId == ASKED && !refreshed) mainExecutor.execute { sayThatItFailed(applicationContext) }
            val followed = WeatherUpdater.followPhone(applicationContext)
            searchAgainIfLost(applicationContext)
            Updater(applicationContext).check(atMostEvery = Duration.ofHours(6))
            WarningUpdater.refresh(applicationContext)
            jobFinished(params, !(refreshed && followed) && triesAgain(params))
        }
        return true
    }

    /** Between the turns, when GPS didn't find the phone: the weather is new enough, unless the phone is elsewhere. */
    private fun searchOnly(params: JobParameters) {
        val last = WeatherStore(applicationContext).place
        WeatherUpdater.followPhone(applicationContext)
        if (WeatherStore(applicationContext).place != last) WarningUpdater.refresh(applicationContext)
        jobFinished(params, false)
        // Only now, because scheduling a job that is running stops it.
        searchAgainIfLost(applicationContext)
    }

    /**
     * Android stops it when the network goes away. Then it runs again once there is one. The app itself only stops one to
     * start it over, as when the person taps the button again, or for good.
     */
    override fun onStopJob(params: JobParameters): Boolean =
        params.stopReason != JobParameters.STOP_REASON_CANCELLED_BY_APP && triesAgain(params)

    /**
     * Has the work of a job that didn't make it tried again, and says whether Android should do so with the same job.
     * It waits twice as long after each time, up to five hours, and a repeating job would skip its turns meanwhile. So
     * that one keeps its turns, and another tries again. The one that the person asked for doesn't run again either,
     * because it would tell them of a failure hours later.
     */
    private fun triesAgain(params: JobParameters): Boolean {
        // The last widget's removal stops it too, and takes it off the list.
        val isWanted = getSystemService(JobScheduler::class.java).getPendingJob(REFRESH) != null
        if (params.jobId == SEARCH) return isWanted
        if (params.jobId != NOW && isWanted) startNow(this)
        return params.jobId == NOW
    }

    companion object {
        private const val NOW = 1

        private const val REFRESH = 3
        private const val ASKED = 4
        private const val SEARCH = 5

        private val FIRST_SEARCH_AFTER = Duration.ofMinutes(5)

        /** Android runs a repeating job at some time in its turn, not at its start. */
        private val OVERDUE_AFTER = Duration.ofMinutes(15)

        fun start(context: Context) {
            startNow(context)
            startRepeating(context)
        }

        private fun startRepeating(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val repeating = job(context, REFRESH).setPeriodic(WeatherStore(context).refreshEvery.toMillis()).build()
            // Scheduling it again would start its period over.
            if (scheduler.getPendingJob(REFRESH)?.intervalMillis != repeating.intervalMillis) {
                scheduler.schedule(repeating)
            }
        }

        private fun job(
            context: Context,
            id: Int,
        ) = JobInfo
            .Builder(id, ComponentName(context, RefreshJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)

        /** Also starts the wait between tries over. */
        fun startNow(context: Context) {
            context.getSystemService(JobScheduler::class.java).schedule(job(context, NOW).build())
        }

        /**
         * For the button of the widget. It doesn't wait for a network, so that it says at once when there is none. Then
         * the new weather comes once there is one.
         */
        fun startAsked(context: Context) {
            // First, because the job can be done at once, and has the last word.
            WeatherWidget.redrawAll(context, isRefreshing = true)
            WeatherStore(context).gpsMisses = 0
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val asked = JobInfo.Builder(ASKED, ComponentName(context, RefreshJob::class.java))
            // Android allows an app only so many that run at once.
            val started = scheduler.schedule(asked.setExpedited(true).build())
            if (started != JobScheduler.RESULT_SUCCESS) scheduler.schedule(asked.setExpedited(false).build())
        }

        private fun sayThatItFailed(context: Context) =
            Toast.makeText(context, R.string.no_weather, Toast.LENGTH_LONG).show()

        /** For when Android held the repeating job back, or stopped the app before it was done. */
        fun startIfOverdue(
            context: Context,
            now: Instant = Instant.now(),
        ) {
            if (WeatherStore(context).isRefreshDue(now, late = OVERDUE_AFTER)) startNow(context)
        }

        /**
         * To call after each search for the phone. When GPS didn't find it, it is asked again after 5 minutes, and then after
         * twice as long each time, until that is as long as until the next refresh, which asks it anyway.
         */
        fun searchAgainIfLost(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val store = WeatherStore(context)
            val phone = PhoneLocation(context)
            scheduler.cancel(SEARCH)
            // Without a place there is no weather at all.
            if (phone.isFoundWithin(FIRST_SEARCH_AFTER) && store.place != null) {
                store.gpsMisses = 0
                return
            }
            val isPossible = store.followsPhone && phone.isAllowed && phone.isAllowedInBackground
            // Without a widget nothing runs in the background.
            if (!isPossible || scheduler.getPendingJob(REFRESH) == null) return
            val wait = FIRST_SEARCH_AFTER.multipliedBy(1L shl store.gpsMisses)
            if (wait >= store.refreshEvery) return
            store.gpsMisses++
            scheduler.schedule(job(context, SEARCH).setMinimumLatency(wait.toMillis()).build())
        }

        /** Takes on a new [WeatherStore.refreshEvery]. Without a widget nothing is running, and nothing starts. */
        fun reschedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(REFRESH) == null) return
            startRepeating(context)
            startIfOverdue(context)
        }

        fun stop(context: Context) {
            GpsListener.stop(context)
            context.getSystemService(JobScheduler::class.java).cancelAll()
        }
    }
}
