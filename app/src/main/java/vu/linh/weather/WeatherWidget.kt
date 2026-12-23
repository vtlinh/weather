package vu.linh.weather

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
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
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale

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

    override fun onDisabled(context: Context) = RefreshJob.stop(context)

    companion object {
        /** In dp, for a launcher that reports no size. */
        private const val USUAL_WIDTH = 340f

        /** The share of the width that widget.xml gives the days. */
        private const val DAYS_SHARE = 0.58f

        /** In dp. Narrower than this, a day's temperatures get hard to read. */
        private const val DAY_MIN_WIDTH = 44f

        /** Whatever width the launcher reports. */
        private const val MIN_DAYS_PER_LINE = 3

        /** What widget.xml and widget_line.xml give the weather's height and a line of days. */
        private const val WEATHER_WEIGHT = 90f
        private const val LINE_WEIGHT = 58f
        private const val LINE_GAP = 6f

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
            val views = sizes.associateWith { draw(context, it.width) }
            views.values.forEach { it.setOnClickPendingIntent(android.R.id.background, openApp) }
            manager.updateAppWidget(id, RemoteViews(views))
        }

        private fun sizesOf(options: Bundle): List<SizeF> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
            } else {
                @Suppress("DEPRECATION")
                options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES)
            }.orEmpty().distinct()

        /**
         * The widget, showing what [WeatherStore] holds. [width], in dp, only decides how many days share
         * a line. The layout fits itself to the space it gets, because some launchers report a size far
         * from the one they show the widget at.
         */
        fun draw(
            context: Context,
            width: Float = USUAL_WIDTH,
            now: Instant = Instant.now(),
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget)
            val store = WeatherStore(context)
            val forecast = store.forecast
            val days = forecast?.weather?.daysFrom(now, store.daysShown).orEmpty()
            val hasWeather = forecast != null && days.isNotEmpty()
            // All of them every time: the launcher redraws the widget it already shows, which keeps what isn't set.
            views.setVisible(R.id.place, hasWeather)
            views.setVisible(R.id.weather, hasWeather)
            views.setVisible(R.id.message, !hasWeather)
            if (forecast == null || days.isEmpty()) {
                val choosePlace = store.place == null && !store.followsPhone
                views.setTextViewText(
                    R.id.message,
                    context.getText(if (choosePlace) R.string.tap_to_choose_place else R.string.no_weather_yet),
                )
                return views
            }

            val isCurrent = Duration.between(forecast.fetchedAt, now) < store.refreshEvery + REFRESH_MARGIN
            views.setTextViewText(R.id.place, placeLine(context, forecast, isCurrent))

            val weather = forecast.weather
            views.setIcon(context, weather.condition, weather.isDay)
            views.setTextViewText(R.id.temperature, context.getString(R.string.degrees, weather.temperature))

            views.removeAllViews(R.id.days)
            val mostPerLine = (width * DAYS_SHARE / DAY_MIN_WIDTH).toInt().coerceAtLeast(MIN_DAYS_PER_LINE)
            val lineCount = ceilDiv(days.size, mostPerLine)
            // As even as possible, so that days on two lines get the most room.
            val perLine = ceilDiv(days.size, lineCount)
            views.setFloat(R.id.days, "setWeightSum", maxOf(WEATHER_WEIGHT, lineCount * (LINE_WEIGHT + LINE_GAP)))
            for (daysOfLine in days.chunked(perLine)) {
                val line = RemoteViews(context.packageName, R.layout.widget_line)
                // The last line may have fewer days, which stay under the ones above.
                line.setFloat(R.id.line, "setWeightSum", perLine.toFloat())
                for (day in daysOfLine) {
                    // Today shows the weather there is, not the worst the day may bring.
                    val showsNow = isCurrent && day == days.first()
                    val condition = if (showsNow) weather.condition else day.condition
                    line.addView(R.id.line, drawDay(context, day, condition, isDay = !showsNow || weather.isDay))
                }
                views.addView(R.id.days, line)
            }
            return views
        }

        private fun ceilDiv(
            count: Int,
            size: Int,
        ) = (count + size - 1) / size

        private fun drawDay(
            context: Context,
            day: Day,
            condition: Condition,
            isDay: Boolean,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_day)
            val weekday = day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            views.setTextViewText(R.id.weekday, weekday)
            views.setIcon(context, condition, isDay)
            views.setTextViewText(R.id.high_low, highLow(context, day))
            return views
        }

        /** The high, then the low, smaller and lighter. One text, so that both shrink together to fit. */
        private fun highLow(
            context: Context,
            day: Day,
        ): CharSequence {
            val text = SpannableStringBuilder(context.getString(R.string.degrees, day.high))
            val lowStart = text.length
            text.append(context.getString(R.string.degrees, day.low))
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
            condition: Condition,
            isDay: Boolean,
        ) {
            setImageViewResource(R.id.icon, if (isDay) condition.dayIcon else condition.nightIcon)
            setContentDescription(R.id.icon, context.getText(condition.label))
        }
    }
}
