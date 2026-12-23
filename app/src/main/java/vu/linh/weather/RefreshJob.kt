package vu.linh.weather

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Keeps the widgets current: every hour, and once right away when a widget appears. */
class RefreshJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            val refreshed = WeatherUpdater.refresh(applicationContext)
            jobFinished(params, params.jobId == NOW && !refreshed)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = params.jobId == NOW

    companion object {
        private const val NOW = 1
        private const val HOURLY = 2

        fun start(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val job = ComponentName(context, RefreshJob::class.java)
            scheduler.schedule(
                JobInfo
                    .Builder(NOW, job)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build(),
            )
            if (scheduler.getPendingJob(HOURLY) == null) {
                // Needs no network: without one it still moves the widget on to the next day.
                scheduler.schedule(
                    JobInfo
                        .Builder(HOURLY, job)
                        .setPeriodic(TimeUnit.HOURS.toMillis(1))
                        .build(),
                )
            }
        }

        fun stop(context: Context) = context.getSystemService(JobScheduler::class.java).cancelAll()
    }
}
