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
            val refreshed = WeatherUpdater.refresh(applicationContext)
            Updater(applicationContext).check(atMostEvery = Duration.ofHours(6))
            WarningUpdater.refresh(applicationContext)
            jobFinished(params, !refreshed)
        }
        return true
    }

    /** Android stops it when the network goes away. Then it runs again once there is one. */
    override fun onStopJob(params: JobParameters): Boolean = true

    companion object {
        private const val NOW = 1

        /** Redrew the widget every hour up to version 1.42, which [WeatherWidget] now does itself. */
        private const val OLD_REDRAW = 2
        private const val REFRESH = 3

        fun start(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            val component = ComponentName(context, RefreshJob::class.java)

            fun job(id: Int) = JobInfo.Builder(id, component).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            scheduler.cancel(OLD_REDRAW)
            scheduler.schedule(job(NOW).build())
            val repeating = job(REFRESH).setPeriodic(WeatherStore(context).refreshEvery.toMillis()).build()
            // Scheduling it again would start its period over.
            if (scheduler.getPendingJob(REFRESH)?.intervalMillis != repeating.intervalMillis) {
                scheduler.schedule(repeating)
            }
        }

        /** Takes on a new [WeatherStore.refreshEvery]. Without a widget nothing is running, and nothing starts. */
        fun reschedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(REFRESH) != null) start(context)
        }

        fun stop(context: Context) = context.getSystemService(JobScheduler::class.java).cancelAll()
    }
}
