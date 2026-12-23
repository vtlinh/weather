package vu.linh.weather

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import java.time.Duration
import java.time.Instant
import kotlin.concurrent.thread

/** Keeps the widgets current: as often as the person wants, and once right away when a widget appears. */
class RefreshJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            val isDue = params.jobId == NOW || isDue(WeatherStore(applicationContext), Instant.now())
            val refreshed = isDue && WeatherUpdater.refresh(applicationContext)
            if (!isDue) WeatherWidget.redrawAll(applicationContext)
            Updater(applicationContext).check(atMostEvery = Duration.ofHours(6))
            jobFinished(params, params.jobId == NOW && !refreshed)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = params.jobId == NOW

    companion object {
        private const val NOW = 1
        private const val REPEATING = 2

        /** However seldom the person wants new weather, the widget moves on to the next hour and day. */
        private val LONGEST_PERIOD = Duration.ofHours(1)

        fun start(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val job = ComponentName(context, RefreshJob::class.java)
            scheduler.schedule(
                JobInfo
                    .Builder(NOW, job)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build(),
            )
            val period = minOf(WeatherStore(context).refreshEvery, LONGEST_PERIOD).toMillis()
            if (scheduler.getPendingJob(REPEATING)?.intervalMillis != period) {
                // Needs no network: without one it still moves the widget on.
                scheduler.schedule(
                    JobInfo
                        .Builder(REPEATING, job)
                        .setPeriodic(period)
                        .build(),
                )
            }
        }

        /** Whether a run of the repeating job should fetch new weather, not only redraw the widget. */
        fun isDue(
            store: WeatherStore,
            now: Instant,
        ): Boolean {
            if (store.refreshEvery <= LONGEST_PERIOD) return true
            // Android runs the job some time within each period, so a run just before the due time counts.
            val dueAge = store.refreshEvery - LONGEST_PERIOD.dividedBy(2)

            fun isOld(forecast: Forecast?) = forecast == null || Duration.between(forecast.fetchedAt, now) >= dueAge
            return isOld(store.forecast) || (store.homeWhenAway != null && isOld(store.homeForecast))
        }

        /** Takes on a new [WeatherStore.refreshEvery]. Without a widget nothing is running, and nothing starts. */
        fun reschedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(REPEATING) != null) start(context)
        }

        fun stop(context: Context) = context.getSystemService(JobScheduler::class.java).cancelAll()
    }
}
