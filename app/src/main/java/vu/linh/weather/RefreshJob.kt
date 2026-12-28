package vu.linh.weather

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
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
            // First for the place last known: the search for the phone can take longer than Android lets the job run.
            val refreshed = WeatherUpdater.refresh(applicationContext)
            if (params.jobId == ASKED) {
                // Also when that gave up without a redraw, or the button would go on turning.
                WeatherWidget.redrawAll(applicationContext)
                if (!refreshed) mainExecutor.execute { sayThatItFailed(applicationContext) }
            }
            val followed = WeatherUpdater.followPhone(applicationContext)
            Updater(applicationContext).check(atMostEvery = Duration.ofHours(6))
            WarningUpdater.refresh(applicationContext)
            jobFinished(params, !(refreshed && followed) && triesAgain(params))
        }
        return true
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
        if (params.jobId != NOW && isWanted) startNow(this)
        return params.jobId == NOW
    }

    companion object {
        private const val NOW = 1

        /** Redrew the widget every hour up to version 1.42, which [WeatherWidget] now does itself. */
        private const val OLD_REDRAW = 2
        private const val REFRESH = 3
        private const val ASKED = 4

        /** Android runs a repeating job at some time in its turn, not at its start. */
        private val OVERDUE_AFTER = Duration.ofMinutes(15)

        fun start(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            scheduler.cancel(OLD_REDRAW)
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
        private fun startNow(context: Context) {
            context.getSystemService(JobScheduler::class.java).schedule(job(context, NOW).build())
        }

        /** For the button of the widget. Without a network it says so, and the new weather comes once there is one. */
        fun startAsked(context: Context) {
            if (context.getSystemService(ConnectivityManager::class.java).activeNetwork == null) {
                sayThatItFailed(context)
                return startNow(context)
            }
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val asked = job(context, ASKED)
            // Android allows an app only so many that run at once.
            val started = scheduler.schedule(asked.setExpedited(true).build())
            if (started != JobScheduler.RESULT_SUCCESS) scheduler.schedule(asked.setExpedited(false).build())
            WeatherWidget.redrawAll(context, isRefreshing = true)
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

        /** Takes on a new [WeatherStore.refreshEvery]. Without a widget nothing is running, and nothing starts. */
        fun reschedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(REFRESH) == null) return
            startRepeating(context)
            startIfOverdue(context)
        }

        fun stop(context: Context) = context.getSystemService(JobScheduler::class.java).cancelAll()
    }
}
