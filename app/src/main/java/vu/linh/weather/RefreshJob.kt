package vu.linh.weather

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import java.time.Duration
import kotlin.concurrent.thread

/** Keeps the widgets current: as often as the person wants, and once right away when a widget appears. */
class RefreshJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            val refreshed = WeatherUpdater.refresh(applicationContext)
            Updater(applicationContext).check(atMostEvery = Duration.ofHours(6))
            jobFinished(params, params.jobId == NOW && !refreshed)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = params.jobId == NOW

    companion object {
        private const val NOW = 1
        private const val REPEATING = 2

        fun start(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val job = ComponentName(context, RefreshJob::class.java)
            scheduler.schedule(
                JobInfo
                    .Builder(NOW, job)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build(),
            )
            val interval = WeatherStore(context).refreshEvery.toMillis()
            if (scheduler.getPendingJob(REPEATING)?.intervalMillis != interval) {
                // Needs no network: without one it still moves the widget on to the next day.
                scheduler.schedule(
                    JobInfo
                        .Builder(REPEATING, job)
                        .setPeriodic(interval)
                        .build(),
                )
            }
        }

        /** Takes on a new [WeatherStore.refreshEvery]. Without a widget nothing is running, and nothing starts. */
        fun reschedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(REPEATING) != null) start(context)
        }

        fun stop(context: Context) = context.getSystemService(JobScheduler::class.java).cancelAll()
    }
}
