package vu.linh.weather

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.RelativeSizeSpan
import android.text.style.TypefaceSpan
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

/** The first day and the first hour that a widget shows, counted from today and from the next hour. */
data class Start(
    val day: Int = 0,
    val hour: Int = 0,
)

/** The part of the days or hours in view, and where its arrows lead. Without arrows it is all of them. */
private data class Line<T>(
    val shown: List<T>,
    val first: Int,
    val earlier: Int,
    val later: Int,
) {
    val hasArrows: Boolean
        get() = earlier != later || earlier != first
}

class WeatherWidget : AppWidgetProvider() {
    /** Also runs after a restart and after an app update, which is what keeps [RefreshJob] scheduled. */
    override fun onUpdate(
        context: Context,
        manager: AppWidgetManager,
        ids: IntArray,
    ) {
        ids.forEach { redraw(context, manager, it) }
        RefreshJob.start(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        options: Bundle,
    ) = redraw(context, manager, id)

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action != TURN) return super.onReceive(context, intent)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val start = Start(intent.getIntExtra(FIRST_DAY, 0), intent.getIntExtra(FIRST_HOUR, 0))
        redraw(context, AppWidgetManager.getInstance(context), id, start)
    }

    override fun onDisabled(context: Context) = RefreshJob.stop(context)

    companion object {
        /** In dp, for a launcher that reports no size. */
        private const val USUAL_WIDTH = 340f

        /** Sent by an arrow, to show other days or hours. */
        private const val TURN = "vu.linh.weather.TURN"
        private const val FIRST_DAY = "first_day"
        private const val FIRST_HOUR = "first_hour"

        /** In dp, the height widget.xml is drawn for, and what the hours add. */
        private const val DESIGN_HEIGHT = 118f
        private const val HOURS_LINE_HEIGHT = 64f

        /** In dp, what widget.xml keeps free at both sides together, and what a line's two arrows take. */
        private const val SIDES = 36f
        private const val ARROWS_WIDTH = 48f

        /** The share of the rest of the width that widget.xml gives the days. */
        private const val DAYS_SHARE = 0.58f

        /** In dp. Narrower than this, the temperatures of a day or an hour get hard to read. */
        private const val COLUMN_MIN_WIDTH = 44f

        /** Whatever width the launcher reports. */
        private const val MIN_DAYS_PER_LINE = 3
        private const val MIN_HOURS_PER_LINE = 6

        /** How late a refresh can be before the widget says when the weather is from. */
        private val REFRESH_MARGIN = Duration.ofHours(2)

        fun redrawAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, WeatherWidget::class.java))
            ids.forEach { redraw(context, manager, it) }
        }

        private fun redraw(
            context: Context,
            manager: AppWidgetManager,
            id: Int,
            start: Start = Start(),
        ) {
            val openApp =
                PendingIntent.getActivity(
                    context,
                    0,
                    Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE,
                )
            // One for each way the phone can be held; the launcher shows the one that fits.
            val sizes = sizesOf(manager.getAppWidgetOptions(id)).ifEmpty { listOf(SizeF(USUAL_WIDTH, 0f)) }
            val views =
                sizes.associateWith { size ->
                    draw(context, size.width, start = start) { arrow, next ->
                        setOnClickPendingIntent(arrow, turnTo(context, id, next))
                    }
                }
            views.values.forEach { it.setOnClickPendingIntent(android.R.id.background, openApp) }
            manager.updateAppWidget(id, RemoteViews(views))
        }

        private fun turnTo(
            context: Context,
            id: Int,
            start: Start,
        ): PendingIntent {
            val intent =
                Intent(context, WeatherWidget::class.java)
                    .setAction(TURN)
                    // Extras don't tell two intents apart, and every arrow needs its own.
                    .setData(Uri.parse("turn:$id/${start.day}/${start.hour}"))
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                    .putExtra(FIRST_DAY, start.day)
                    .putExtra(FIRST_HOUR, start.hour)
            return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        }

        private fun sizesOf(options: Bundle): List<SizeF> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            } else {
                @Suppress("DEPRECATION")
                options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            }.orEmpty().distinct()

        /**
         * The widget, showing what [WeatherStore] holds. [width], in dp, only decides how many days or
         * hours a line shows. The layout fits itself to the space it gets, because some launchers report a size far
         * from the one they show the widget at.
         *
         * [start] says which days and hours come first. For each arrow shown, [onArrow] gets its view and what it leads to.
         */
        fun draw(
            context: Context,
            width: Float = USUAL_WIDTH,
            now: Instant = Instant.now(),
            start: Start = Start(),
            onArrow: RemoteViews.(arrow: Int, next: Start) -> Unit = { _, _ -> },
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget)
            val store = WeatherStore(context)
            val forecast = store.forecast
            val days = forecast?.weather?.daysFrom(now, store.daysShown).orEmpty()
            val hasWeather = forecast != null && days.isNotEmpty()
            // All of them every time: the launcher redraws the widget it already shows, which keeps what isn't set.
            views.setVisible(R.id.top, hasWeather)
            views.setVisible(R.id.weather, hasWeather)
            views.setVisible(R.id.message, !hasWeather)
            val hours =
                if (hasWeather) {
                    forecast.weather.hoursFrom(
                        now,
                        store.hoursShown,
                        store.hourStep,
                    )
                } else {
                    emptyList()
                }
            views.setVisible(R.id.hours_line, hours.isNotEmpty())
            if (forecast == null || days.isEmpty()) {
                val choosePlace = store.place == null && !store.followsPhone
                views.setTextViewText(
                    R.id.message,
                    context.getText(if (choosePlace) R.string.tap_to_choose_place else R.string.no_weather_yet),
                )
                return views
            }

            val staleAfter = store.refreshEvery + REFRESH_MARGIN
            val isCurrent = Duration.between(forecast.fetchedAt, now) < staleAfter
            views.setTextViewText(R.id.place, placeLine(context, forecast, isCurrent))

            val unit = store.temperatureUnit
            val weather = forecast.weatherAt(now)
            views.setIcon(context, R.id.icon, weather.condition, weather.isDay)
            views.setTextViewText(
                R.id.temperature,
                context.getString(R.string.degrees, unit.degrees(weather.temperature)),
            )

            val home = if (store.homeWhenAway == null) null else store.homeForecast
            val showsHome = home != null && Duration.between(home.fetchedAt, now) < staleAfter
            views.setVisible(R.id.home, showsHome)
            if (home != null && showsHome) {
                val homeWeather = home.weatherAt(now)
                val temperature = context.getString(R.string.home_temperature, unit.degrees(homeWeather.temperature))
                views.setTextViewText(R.id.home_temperature, temperature)
                views.setIcon(context, R.id.home_icon, homeWeather.condition, homeWeather.isDay)
            }

            val dayLine = days.lineFrom(start.day, (width - SIDES) * DAYS_SHARE, MIN_DAYS_PER_LINE)
            val hourLine = hours.lineFrom(start.hour, width - SIDES, MIN_HOURS_PER_LINE)
            val shownStart = Start(dayLine.first, hourLine.first)

            views.removeAllViews(R.id.days)
            dayLine.shown.forEachIndexed { index, day ->
                // Today shows the weather there is, not the worst the day may bring.
                val showsNow = isCurrent && day == days.first()
                val condition = if (showsNow) weather.condition else day.condition
                val isLast = !dayLine.hasArrows && index == dayLine.shown.lastIndex
                val layout = if (isLast) R.layout.widget_column_last else R.layout.widget_column
                views.addView(R.id.days, drawDay(context, layout, day, unit, condition, !showsNow || weather.isDay))
            }
            views.setVisible(R.id.earlier_days, dayLine.hasArrows)
            views.setVisible(R.id.later_days, dayLine.hasArrows)
            if (dayLine.hasArrows) {
                views.onArrow(R.id.earlier_days, shownStart.copy(day = dayLine.earlier))
                views.onArrow(R.id.later_days, shownStart.copy(day = dayLine.later))
            }

            views.removeAllViews(R.id.hours)
            hourLine.shown.forEachIndexed { index, hour ->
                val layout =
                    when {
                        hourLine.hasArrows || hourLine.shown.size == 1 -> R.layout.widget_column
                        index == 0 -> R.layout.widget_column_first
                        index == hourLine.shown.lastIndex -> R.layout.widget_column_last
                        else -> R.layout.widget_column
                    }
                views.addView(R.id.hours, drawHour(context, layout, hour, unit))
            }
            views.setVisible(R.id.earlier_hours, hourLine.hasArrows)
            views.setVisible(R.id.later_hours, hourLine.hasArrows)
            if (hourLine.hasArrows) {
                views.onArrow(R.id.earlier_hours, shownStart.copy(hour = hourLine.earlier))
                views.onArrow(R.id.later_hours, shownStart.copy(hour = hourLine.later))
            }
            return views
        }

        /** In dp, how high the widget is meant to be. */
        fun designHeight(context: Context): Float =
            DESIGN_HEIGHT + if (WeatherStore(context).hoursShown > 0) HOURS_LINE_HEIGHT else 0f

        /** What of this list a line of [width] shows, from [first] on. It is always full: the last ones move up. */
        private fun <T> List<T>.lineFrom(
            first: Int,
            width: Float,
            minimum: Int,
        ): Line<T> {
            fun room(width: Float) = (width / COLUMN_MIN_WIDTH).toInt().coerceAtLeast(minimum)
            if (size <= room(width)) return Line(this, 0, 0, 0)
            val perLine = room(width - ARROWS_WIDTH)
            val last = size - perLine
            val start = first.coerceIn(0, last)
            return Line(
                shown = subList(start, start + perLine),
                first = start,
                // Around in a loop.
                earlier = if (start == 0) last else maxOf(0, start - perLine),
                later = if (start == last) 0 else minOf(last, start + perLine),
            )
        }

        private fun drawDay(
            context: Context,
            layout: Int,
            day: Day,
            unit: TemperatureUnit,
            condition: Condition,
            isDay: Boolean,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, layout)
            val weekday = day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            views.setTextViewText(R.id.time, weekday)
            views.setIcon(context, R.id.icon, condition, isDay)
            views.setTextViewText(R.id.temperatures, highLow(context, day, unit))
            return views
        }

        private fun drawHour(
            context: Context,
            layout: Int,
            hour: Hour,
            unit: TemperatureUnit,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, layout)
            val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h a"
            views.setTextViewText(R.id.time, DateTimeFormatter.ofPattern(pattern).format(hour.time))
            views.setIcon(context, R.id.icon, hour.condition, hour.isDay)
            views.setTextViewText(
                R.id.temperatures,
                context.getString(R.string.degrees, unit.degrees(hour.temperature)),
            )
            return views
        }

        /** The high, then the low, smaller and lighter. One text, so that both shrink together to fit. */
        private fun highLow(
            context: Context,
            day: Day,
            unit: TemperatureUnit,
        ): CharSequence {
            val text = SpannableStringBuilder(context.getString(R.string.degrees, unit.degrees(day.high)))
            val lowStart = text.length
            text.append(context.getString(R.string.degrees, unit.degrees(day.low)))
            for (span in listOf(RelativeSizeSpan(0.8f), TypefaceSpan("sans-serif-light"))) {
                text.setSpan(span, lowStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            return text
        }

        /** The place, and once the current weather is no longer current, the time it is from. */
        private fun placeLine(
            context: Context,
            forecast: Forecast,
            isCurrent: Boolean,
        ): String {
            if (isCurrent) return forecast.placeName
            val time = DateFormat.getTimeFormat(context).format(Date.from(forecast.fetchedAt))
            return context.getString(R.string.place_at_time, forecast.placeName, time)
        }

        private fun RemoteViews.setVisible(
            id: Int,
            visible: Boolean,
        ) = setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)

        private fun RemoteViews.setIcon(
            context: Context,
            id: Int,
            condition: Condition,
            isDay: Boolean,
        ) {
            setImageViewResource(id, if (isDay) condition.dayIcon else condition.nightIcon)
            setContentDescription(id, context.getText(condition.label))
        }
    }
}
