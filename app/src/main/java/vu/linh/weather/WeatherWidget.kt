package vu.linh.weather

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.RelativeSizeSpan
import android.text.style.TypefaceSpan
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

    override fun onDisabled(context: Context) = RefreshJob.stop(context)

    companion object {
        private val STALE_AFTER = Duration.ofHours(3)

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
            val views = draw(context)
            views.setOnClickPendingIntent(android.R.id.background, openApp)
            manager.updateAppWidget(id, views)
        }

        /**
         * The widget, showing what [WeatherStore] holds. Its layout fits itself to the space it gets,
         * because some launchers report a size far from the one they show the widget at.
         */
        fun draw(
            context: Context,
            now: Instant = Instant.now(),
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget)
            val store = WeatherStore(context)
            val forecast = store.forecast
            val days = forecast?.weather?.daysFrom(now).orEmpty()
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

            views.setTextViewText(R.id.place, placeLine(context, forecast, now))

            val weather = forecast.weather
            views.setIcon(context, weather.condition, weather.isDay)
            views.setTextViewText(R.id.temperature, context.getString(R.string.degrees, weather.temperature))

            views.removeAllViews(R.id.days)
            days.forEach { views.addView(R.id.days, drawDay(context, it)) }
            return views
        }

        private fun drawDay(
            context: Context,
            day: Day,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_day)
            val weekday = day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            views.setTextViewText(R.id.weekday, weekday)
            views.setIcon(context, day.condition, isDay = true)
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
            now: Instant,
        ): String {
            if (Duration.between(forecast.fetchedAt, now) < STALE_AFTER) return forecast.placeName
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
