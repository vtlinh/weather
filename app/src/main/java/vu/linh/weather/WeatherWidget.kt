package vu.linh.weather

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.util.SizeF
import android.util.TypedValue.COMPLEX_UNIT_DIP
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
        /** The widget the sizes below are drawn for; others scale them. */
        val DESIGN_SIZE = SizeF(340f, 118f)

        /** Narrower than this, the widget shows only the current weather. */
        private const val DAYS_MIN_WIDTH = 220f

        /** Lower than this, the widget leaves out the place's name. */
        private const val PLACE_MIN_HEIGHT = 70f

        /** What the current weather alone is drawn for, in place of [DESIGN_SIZE]'s width. */
        private const val WIDTH_WITHOUT_DAYS = 150f

        /** What the weather without the place's name is drawn for, in place of [DESIGN_SIZE]'s height. */
        private const val HEIGHT_WITHOUT_PLACE = 68f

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
            // One size for each way the phone can be held.
            val sizes = sizesOf(manager.getAppWidgetOptions(id)).ifEmpty { listOf(DESIGN_SIZE) }
            val views = sizes.associateWith { draw(context, it) }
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

        /** The widget at [size] in dp, showing what [WeatherStore] holds. */
        fun draw(
            context: Context,
            size: SizeF,
            now: Instant = Instant.now(),
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget)
            val store = WeatherStore(context)
            val forecast = store.forecast
            val days = forecast?.weather?.daysFrom(now).orEmpty()
            if (forecast == null || days.isEmpty()) {
                val choosePlace = store.place == null && !store.followsPhone
                views.setTextViewText(
                    R.id.message,
                    context.getText(if (choosePlace) R.string.tap_to_choose_place else R.string.no_weather_yet),
                )
                views.setViewVisibility(R.id.message, View.VISIBLE)
                views.setViewVisibility(R.id.weather, View.GONE)
                views.setViewVisibility(R.id.place, View.GONE)
                return views
            }

            val showDays = size.width >= DAYS_MIN_WIDTH
            val showPlace = size.height >= PLACE_MIN_HEIGHT
            val scale =
                minOf(
                    size.width / if (showDays) DESIGN_SIZE.width else WIDTH_WITHOUT_DAYS,
                    size.height / if (showPlace) DESIGN_SIZE.height else HEIGHT_WITHOUT_PLACE,
                ).coerceIn(0.6f, 1.6f)

            views.setViewVisibility(R.id.place, if (showPlace) View.VISIBLE else View.GONE)
            views.setTextViewText(R.id.place, placeLine(context, forecast, now))
            views.setTextSize(R.id.place, 13f * scale)
            val density = context.resources.displayMetrics.density
            val sidePadding = (18 * scale * density).toInt()
            views.setViewPadding(R.id.place, sidePadding, (13 * scale * density).toInt(), sidePadding, 0)

            val weather = forecast.weather
            views.setIcon(context, weather.condition, weather.isDay, 36f * scale)
            views.setTextViewText(R.id.temperature, context.getString(R.string.degrees, weather.temperature))
            views.setTextSize(R.id.temperature, 40f * scale)

            views.setViewVisibility(R.id.days, if (showDays) View.VISIBLE else View.GONE)
            views.removeAllViews(R.id.days)
            if (showDays) days.forEach { views.addView(R.id.days, drawDay(context, it, scale)) }
            return views
        }

        private fun drawDay(
            context: Context,
            day: Day,
            scale: Float,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_day)
            val weekday = day.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            views.setTextViewText(R.id.weekday, weekday)
            views.setTextSize(R.id.weekday, 13f * scale)
            views.setIcon(context, day.condition, isDay = true, 20f * scale)
            views.setTextViewText(R.id.high, context.getString(R.string.degrees, day.high))
            views.setTextSize(R.id.high, 14.5f * scale)
            views.setTextViewText(R.id.low, context.getString(R.string.degrees, day.low))
            views.setTextSize(R.id.low, 11.5f * scale)
            return views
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

        private fun RemoteViews.setTextSize(
            id: Int,
            dp: Float,
        ) = setTextViewTextSize(id, COMPLEX_UNIT_DIP, dp)

        private fun RemoteViews.setIcon(
            context: Context,
            condition: Condition,
            isDay: Boolean,
            dp: Float,
        ) {
            setImageViewResource(R.id.icon, if (isDay) condition.dayIcon else condition.nightIcon)
            setContentDescription(R.id.icon, context.getText(condition.label))
            setViewLayoutWidth(R.id.icon, dp, COMPLEX_UNIT_DIP)
            setViewLayoutHeight(R.id.icon, dp, COMPLEX_UNIT_DIP)
        }
    }
}
