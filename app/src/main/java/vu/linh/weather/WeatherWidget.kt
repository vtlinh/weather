package vu.linh.weather

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.util.SizeF
import android.widget.RemoteViews
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class WeatherWidget : AppWidgetProvider() {
    /** Also runs after a restart and after an app update, which is what keeps [RefreshJob] scheduled. */
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray,
    ) {
        showNews(context, manager, ids)
        RefreshJob.start(context)
    }

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        when (intent.action) {
            NEXT_HOUR -> {
                RefreshJob.startIfOverdue(context)
                redrawAll(context)
            }

            RainAlert.DUE -> {
                redrawAll(context)
            }

            REFRESH -> {
                RefreshJob.startAsked(context)
            }

            NEXT_PLACE -> {
                WeatherStore(context).showNextPlace()
                RefreshJob.startIfOverdue(context)
                redrawAll(context)
            }

            TURN -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                val start = Start(intent.getIntExtra(FIRST_DAY, 0), intent.getIntExtra(FIRST_HOUR, 0))
                redraw(context, AppWidgetManager.getInstance(context), id, start)
            }

            else -> {
                super.onReceive(context, intent)
            }
        }
    }

    override fun onDisabled(context: Context) {
        RefreshJob.stop(context)
        context.getSystemService(AlarmManager::class.java).cancel(nextHour(context))
        RainAlert.stop(context)
    }

    companion object {
        /** Sent by an arrow, to show other days or hours. */
        private const val TURN = "vu.linh.weather.TURN"

        /** Sent by a tap on the place's name, when there are others. */
        private const val NEXT_PLACE = "vu.linh.weather.NEXT_PLACE"

        /** Sent by the refresh button. */
        private const val REFRESH = "vu.linh.weather.REFRESH"

        /** Sent by an alarm, to move on to the next hour, also without new weather. */
        private const val NEXT_HOUR = "vu.linh.weather.NEXT_HOUR"
        private val ALARM_WINDOW = Duration.ofMinutes(10)
        private const val FIRST_DAY = "first_day"
        private const val FIRST_HOUR = "first_hour"

        /** With [isRefreshing], the refresh button turns until the next time, and a place without weather says that it loads. */
        fun redrawAll(
            context: Context,
            isRefreshing: Boolean = WeatherUpdater.isRefreshing,
        ) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, WeatherWidget::class.java))
            if (ids.isNotEmpty()) showNews(context, manager, ids, isRefreshing)
        }

        /** Shows the hour or the forecast that is new, and tells of the rain that is due with it and of new warnings. */
        private fun showNews(
            context: Context,
            manager: AppWidgetManager,
            ids: IntArray,
            isRefreshing: Boolean = WeatherUpdater.isRefreshing,
        ) {
            redrawNextHour(context)
            ids.forEach { redraw(context, manager, it, isRefreshing = isRefreshing) }
            RainAlert.update(context)
            WarningAlert.update(context)
        }

        private fun nextHour(context: Context): PendingIntent = broadcast(context, NEXT_HOUR)

        /** Sends [action] to this widget, [with] what tells it more. */
        fun broadcast(
            context: Context,
            action: String,
            with: Intent.() -> Unit = {},
        ): PendingIntent {
            val intent = Intent(context, WeatherWidget::class.java).setAction(action).apply(with)
            return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        }

        /** Doesn't wake the phone: a phone that sleeps through the hour gets it when it wakes up. */
        private fun redrawNextHour(context: Context) {
            // The place's hours, because in some countries they begin at half past the phone's.
            val zone = WeatherStore(context).shownForecast?.weather?.zone ?: ZoneId.systemDefault()
            val next =
                Instant
                    .now()
                    .atZone(zone)
                    .truncatedTo(ChronoUnit.HOURS)
                    .plusHours(1)
            context.getSystemService(AlarmManager::class.java).setWindow(
                AlarmManager.RTC,
                next.toInstant().toEpochMilli(),
                ALARM_WINDOW.toMillis(),
                nextHour(context),
            )
        }

        private fun redraw(
            context: Context,
            manager: AppWidgetManager,
            id: Int,
            start: Start = Start(),
            isRefreshing: Boolean = WeatherUpdater.isRefreshing,
        ) = manager.updateAppWidget(id, drawForLauncher(context, id, start, isRefreshing))

        /**
         * What the launcher gets: the widget [id] with its hours, and without them for where it is too low. The launcher
         * chooses by the space the widget really has, which can differ from the size it reports to the app.
         */
        fun drawForLauncher(
            context: Context,
            id: Int,
            start: Start = Start(),
            isRefreshing: Boolean = WeatherUpdater.isRefreshing,
        ): RemoteViews {
            fun drawn(showsHours: Boolean): RemoteViews {
                val views =
                    draw(context, start = start, isRefreshing = isRefreshing, showsHours = showsHours) { arrow, next ->
                        setOnClickPendingIntent(arrow, turnTo(context, id, next))
                    }
                // Without an intent, a tap does nothing.
                val holds = WeatherStore(context).holdsForSettings
                views.setOnClickPendingIntent(android.R.id.background, if (holds) null else openApp(context))
                // It says what is missing, which only the settings can change.
                views.setOnClickPendingIntent(R.id.message, openApp(context))
                views.setOnClickPendingIntent(R.id.next_place, broadcast(context, NEXT_PLACE))
                views.setOnClickPendingIntent(R.id.refresh, broadcast(context, REFRESH))
                views.setOnClickPendingIntent(R.id.open_settings, openApp(context))
                return views
            }
            val withoutHours = drawn(showsHours = false)
            if (WeatherStore(context).hoursShown == 0) return withoutHours
            // The launcher takes the largest that fits. Any width does.
            return RemoteViews(
                mapOf(
                    SizeF(1f, 1f) to withoutHours,
                    SizeF(1f, WidgetDrawing.MIN_HEIGHT_WITH_HOURS) to drawn(showsHours = true),
                ),
            )
        }

        private fun turnTo(
            context: Context,
            id: Int,
            start: Start,
        ): PendingIntent =
            broadcast(context, TURN) {
                // Extras don't tell two intents apart, and every arrow needs its own.
                data = Uri.parse("turn:$id/${start.day}/${start.hour}")
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                putExtra(FIRST_DAY, start.day)
                putExtra(FIRST_HOUR, start.hour)
            }

        /** On time by itself, in the time zone of the place in view. None while that is unknown, for lack of its weather. */
        private fun clock(context: Context): RemoteViews? {
            val store = WeatherStore(context)
            val shown = store.shown
            // Where the phone just came, the saved weather is still that of the last place.
            val hasPhoneTime = shown == null || (store.followsPhone && shown.favoriteId == null)
            val zone = if (hasPhoneTime) null else store.shownForecast?.weather?.zone ?: return null
            val views = RemoteViews(context.packageName, store.clockStyle.layout)
            // Null is the phone's. Set every time: the launcher keeps the last place's on the widget it already shows.
            views.setString(R.id.clock, "setTimeZone", zone?.id)
            // Android uses the one that the phone's settings ask for.
            for ((format, pattern) in mapOf("setFormat12Hour" to "h:mm", "setFormat24Hour" to "HH:mm")) {
                views.setCharSequence(R.id.clock, format, store.look.shadowed(context, pattern))
            }
            return views
        }

        private fun openClock(context: Context): PendingIntent =
            open(context, Intent(AlarmClock.ACTION_SHOW_ALARMS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

        /** What [WidgetDrawing] draws, with a clock, where a tap on a day or the clock opens it. */
        fun draw(
            context: Context,
            now: Instant = Instant.now(),
            start: Start = Start(),
            isRefreshing: Boolean = false,
            showsHours: Boolean = true,
            onArrow: RemoteViews.(arrow: Int, next: Start) -> Unit = { _, _ -> },
        ): RemoteViews {
            val views =
                WidgetDrawing.draw(
                    context,
                    now,
                    start,
                    isRefreshing,
                    showsHours,
                    clock = clock(context),
                    onDay = { column, day -> setOnClickPendingIntent(column, DayActivity.open(context, day)) },
                    onArrow = onArrow,
                )
            for (id in listOf(R.id.open_clock_middle, R.id.open_clock_corner)) {
                views.setOnClickPendingIntent(id, openClock(context))
            }
            return views
        }
    }
}
