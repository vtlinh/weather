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
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

/** The first day and the first hour that a widget shows, counted from today and from the next hour. */
data class Start(
    val day: Int = 0,
    val hour: Int = 0,
)

/** The part of the days or hours in view, and where its arrows lead. At an end, there is none that way. */
private data class Line<T>(
    val shown: List<T>,
    val first: Int,
    val earlier: Int?,
    val later: Int?,
)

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
        private const val HOURS_LINE_HEIGHT = 82f

        /** The weights that widget.xml shares out to a line of days, for 58 of them: more of its height with a chance of rain. */
        private const val DAYS_WEIGHTS = 90f
        private const val DAYS_WEIGHTS_WITH_CHANCE = 74f

        /** In dp, what widget.xml keeps free at both sides together, and the room of a line's two arrows. */
        private const val SIDES = 36f
        private const val ARROWS_WIDTH = 28f

        private const val DAYS_PER_LINE = 4

        /** Whatever width the launcher reports. */
        private const val MIN_HOURS_PER_LINE = 6

        /** In dp. Narrower than this, an hour gets hard to read. */
        private const val HOUR_MIN_WIDTH = 44f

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
         * The widget, showing what [WeatherStore] holds. [width], in dp, only decides how many hours a
         * line shows. The layout fits itself to the space it gets, because some launchers report a size far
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

            val dayLine = days.lineFrom(start.day, DAYS_PER_LINE)
            val hourLine = hours.lineFrom(start.hour, hoursPerLine(hours.size, width - SIDES))
            val shownStart = Start(dayLine.first, hourLine.first)

            /** An arrow that leads nowhere is hidden. */
            fun showArrow(
                arrow: Int,
                room: Int,
                next: Start?,
            ) {
                views.setVisible(arrow, next != null)
                views.setVisible(room, next != null)
                if (next != null) views.onArrow(arrow, next)
            }

            val showsChance = store.showsChanceOfRain
            val daysWeights = if (showsChance) DAYS_WEIGHTS_WITH_CHANCE else DAYS_WEIGHTS
            views.setFloat(R.id.days_box, "setWeightSum", daysWeights)
            views.removeAllViews(R.id.days)
            dayLine.shown.forEachIndexed { index, day ->
                // Today shows the weather there is, not the worst the day may bring.
                val showsNow = isCurrent && day == days.first()
                val condition = if (showsNow) weather.condition else day.condition
                val isAtSide = dayLine.later == null && index == dayLine.shown.lastIndex
                val layout = if (isAtSide) R.layout.widget_column_last else R.layout.widget_column
                val column = drawDay(context, layout, day, unit, condition, !showsNow || weather.isDay)
                if (showsChance) column.showChance(context, day.chanceOfRain)
                views.addView(R.id.days, column)
            }
            showArrow(R.id.earlier_days, R.id.earlier_days_room, dayLine.earlier?.let { shownStart.copy(day = it) })
            showArrow(R.id.later_days, R.id.later_days_room, dayLine.later?.let { shownStart.copy(day = it) })

            views.removeAllViews(R.id.hours)
            hourLine.shown.forEachIndexed { index, hour ->
                val layout =
                    when {
                        hourLine.shown.size == 1 -> R.layout.widget_column
                        hourLine.earlier == null && index == 0 -> R.layout.widget_column_first
                        hourLine.later == null && index == hourLine.shown.lastIndex -> R.layout.widget_column_last
                        else -> R.layout.widget_column
                    }
                val column = drawHour(context, layout, hour, unit)
                val dayBefore =
                    hourLine.shown
                        .getOrNull(index - 1)
                        ?.time
                        ?.toLocalDate()
                val date = hour.time.toLocalDate()
                column.setTextViewText(R.id.day, if (date == dayBefore) "" else weekday(date))
                column.setVisible(R.id.day, true)
                if (showsChance) column.showChance(context, hour.chanceOfRain)
                views.addView(R.id.hours, column)
            }
            showArrow(R.id.earlier_hours, R.id.earlier_hours_room, hourLine.earlier?.let { shownStart.copy(hour = it) })
            showArrow(R.id.later_hours, R.id.later_hours_room, hourLine.later?.let { shownStart.copy(hour = it) })
            return views
        }

        /** In dp, how high the widget is meant to be. */
        fun designHeight(context: Context): Float =
            DESIGN_HEIGHT + if (WeatherStore(context).hoursShown > 0) HOURS_LINE_HEIGHT else 0f

        /** How many of [count] hours a line of [width] has room for, beside its arrows if it needs them. */
        private fun hoursPerLine(
            count: Int,
            width: Float,
        ): Int {
            fun room(width: Float) = (width / HOUR_MIN_WIDTH).toInt().coerceAtLeast(MIN_HOURS_PER_LINE)
            return if (count <= room(width)) count else room(width - ARROWS_WIDTH)
        }

        /** What of this list a line shows, from [first] on. It is always full: the last ones move up. */
        private fun <T> List<T>.lineFrom(
            first: Int,
            perLine: Int,
        ): Line<T> {
            val last = maxOf(0, size - perLine)
            val start = first.coerceIn(0, last)
            return Line(
                shown = drop(start).take(perLine),
                first = start,
                earlier = if (start == 0) null else maxOf(0, start - perLine),
                later = if (start == last) null else minOf(last, start + perLine),
            )
        }

        private fun weekday(date: LocalDate): String =
            date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())

        /** An unknown [percent] keeps its place empty, so that the columns stay level. */
        private fun RemoteViews.showChance(
            context: Context,
            percent: Int?,
        ) {
            setTextViewText(R.id.chance, percent?.let { context.getString(R.string.percent, it) }.orEmpty())
            setVisible(R.id.chance, true)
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
            views.setTextViewText(R.id.time, weekday(day.date))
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
