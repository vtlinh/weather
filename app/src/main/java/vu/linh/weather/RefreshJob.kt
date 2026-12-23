package vu.linh.weather

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import java.time.Duration
import kotlin.concurrent.thread

/**
 * Keeps the widgets current: as often as the person wants, and once right away when a widget appears. Fetching waits
 * for a network, and starts as soon as there is one when it is overdue.
 */
class RefreshJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            if (params.jobId == REDRAW) {
                WeatherWidget.redrawAll(applicationContext)
                jobFinished(params, false)
            } else {
                val refreshed = WeatherUpdater.refresh(applicationContext)
                Updater(applicationContext).check(atMostEvery = Duration.ofHours(6))
                jobFinished(params, !refreshed)
            }
        }
        return true
    }

    /** Android stops it when the network goes away. Then it runs again once there is one. */
    override fun onStopJob(params: JobParameters): Boolean = params.jobId != REDRAW

    companion object {
        private const val NOW = 1
        private const val REDRAW = 2
        private const val REFRESH = 3

        fun start(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val component = ComponentName(context, RefreshJob::class.java)

            fun job(id: Int) = JobInfo.Builder(id, component)

            fun repeat(
                job: JobInfo.Builder,
                every: Duration,
            ) {
                val info = job.setPeriodic(every.toMillis()).build()
                // Scheduling it again would start its period over.
                if (scheduler.getPendingJob(info.id)?.intervalMillis != info.intervalMillis) scheduler.schedule(info)
            }
            scheduler.schedule(job(NOW).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build())
            // However seldom new weather comes, the widget moves on to the next hour and day, also without a network.
            repeat(job(REDRAW), every = Duration.ofHours(1))
            repeat(
                job(REFRESH).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY),
                every = WeatherStore(context).refreshEvery,
            )
        }

        /** Takes on a new [WeatherStore.refreshEvery]. Without a widget nothing is running, and nothing starts. */
        fun reschedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(REDRAW) != null) start(context)
        }

        fun stop(context: Context) = context.getSystemService(JobScheduler::class.java).cancelAll()
    }
}
