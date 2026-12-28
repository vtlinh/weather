package vu.linh.weather

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.net.Uri
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.RelativeSizeSpan
import android.text.style.TypefaceSpan
import android.util.SizeF
import android.view.Gravity
import android.view.View
import android.widget.RemoteViews
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The first day and the first [Moment] that a widget shows, counted from today and from the next hour. */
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
        showNews(context, manager, ids)
        RefreshJob.start(context)
    }

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        if (intent.action == NEXT_HOUR) RefreshJob.startIfOverdue(context)
        if (intent.action == NEXT_HOUR || intent.action == RainAlert.DUE) return redrawAll(context)
        if (intent.action == REFRESH) return RefreshJob.startAsked(context)
        if (intent.action == NEXT_PLACE) {
            WeatherStore(context).showNextPlace()
            RefreshJob.startIfOverdue(context)
            return redrawAll(context)
        }
        if (intent.action != TURN) return super.onReceive(context, intent)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val start = Start(intent.getIntExtra(FIRST_DAY, 0), intent.getIntExtra(FIRST_HOUR, 0))
        redraw(context, AppWidgetManager.getInstance(context), id, start)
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

        /** In dp, the height widget.xml is drawn for, and what the hours add. */
        private const val DESIGN_HEIGHT = 118f
        private const val HOURS_LINE_HEIGHT = 102f

        /** In dp. In a lower widget, a line of hours would leave everything too small to read. */
        private const val MIN_HEIGHT_WITH_HOURS = 150f

        /** The weights that widget.xml shares out to a line of days, for 58 of them: more of its height with a chance of rain. */
        private const val DAYS_WEIGHTS = 90f
        private const val DAYS_WEIGHTS_WITH_CHANCE = 74f

        /** In dp, on a usual phone. What the lines fill, and a column just wide enough for its texts. */
        private const val HOURS_WIDTH = 348f
        private const val DAYS_WIDTH = 202f
        private const val COLUMN_WIDTH = 48f

        /** More get too small to read. */
        private const val MAX_HIGHLIGHTS = 2

        /** What widget.xml shares out to the current weather, and to the picture that gives the temperature its width. */
        private const val ICON_WEIGHT = 36f
        private const val HIGHLIGHTS_WEIGHT = 14f
        private const val TEMPERATURE_WEIGHT = 48f
        private const val TEMPERATURE_WIDTH_WEIGHT = 21f

        /** In the same weights. The line shrinks to fit, so a longer one would be too small to read. */
        private const val MAX_WARNING_WIDTH = 200f

        /** Text sizes are rounded, which must not make the text too wide for its place. */
        private const val WIDTH_MARGIN = 1.03f

        /** The weight of a column in widget_column.xml and widget_hour.xml, where that of a gap in widget_gap.xml is 1. */
        private const val COLUMN_WEIGHT = 4

        private val ARROWS =
            mapOf(
                R.id.earlier_days to R.drawable.earlier,
                R.id.later_days to R.drawable.later,
                R.id.earlier_hours to R.drawable.earlier,
                R.id.later_hours to R.drawable.later,
            )

        /** Those of widget_hour.xml that lower a temperature on the curve, with how far each does. */
        private val LOWERING =
            mapOf(R.id.lower_by_8 to 8, R.id.lower_by_4 to 4, R.id.lower_by_2 to 2, R.id.lower_by_1 to 1)

        /** In dp, of the line through the temperatures. Without icons only its color tells the weather. */
        private const val LINE_THICKNESS = 2f
        private const val LINE_THICKNESS_WITHOUT_ICONS = 3.5f

        /** Without the line, what widget_hour.xml shares out to a temperature, for 16 of them, and what lies above it. */
        private const val TEMPERATURE_WEIGHTS_WITHOUT_LINE = 24f
        private const val DEPTH_WITHOUT_LINE = 3

        /** How late a refresh can be before the widget says when the weather is from. */
        private val REFRESH_MARGIN = Duration.ofHours(2)

        /** With [isRefreshing], the refresh button turns until the next time. */
        fun redrawAll(
            context: Context,
            isRefreshing: Boolean = false,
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
            isRefreshing: Boolean = false,
        ) {
            redrawNextHour(context)
            ids.forEach { redraw(context, manager, it, isRefreshing = isRefreshing) }
            RainAlert.update(context)
            WarningAlert.update(context)
        }

        private fun nextHour(context: Context): PendingIntent = broadcast(context, NEXT_HOUR)

        private fun broadcast(
            context: Context,
            action: String,
        ): PendingIntent {
            val intent = Intent(context, WeatherWidget::class.java).setAction(action)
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
            isRefreshing: Boolean = false,
        ) = manager.updateAppWidget(id, drawForLauncher(context, id, start, isRefreshing))

        /**
         * What the launcher gets: the widget [id] with its hours, and without them for where it is too low. The launcher
         * chooses by the space the widget really has, which can differ from the size it reports to the app.
         */
        fun drawForLauncher(
            context: Context,
            id: Int,
            start: Start = Start(),
            isRefreshing: Boolean = false,
        ): RemoteViews {
            fun drawn(showsHours: Boolean): RemoteViews {
                val views =
                    draw(
                        context,
                        start = start,
                        isRefreshing = isRefreshing,
                        showsHours = showsHours,
                    ) { arrow, next -> setOnClickPendingIntent(arrow, turnTo(context, id, next)) }
                views.setOnClickPendingIntent(android.R.id.background, openApp(context))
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
                    SizeF(1f, MIN_HEIGHT_WITH_HOURS) to drawn(showsHours = true),
                ),
            )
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

        /**
         * The widget, showing what [WeatherStore] holds. It fits itself to the space it gets.
         *
         * [start] says which days and hours come first. While [isRefreshing], the refresh button turns.
         * Without [showsHours], the line of hours is left out, also if the person wants it. For each arrow shown, [onArrow] gets its view and what it leads to.
         */
        fun draw(
            context: Context,
            now: Instant = Instant.now(),
            start: Start = Start(),
            isRefreshing: Boolean = false,
            showsHours: Boolean = true,
            onArrow: RemoteViews.(arrow: Int, next: Start) -> Unit = { _, _ -> },
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget)
            val store = WeatherStore(context)
            val look = store.look
            look.paintTexts(
                context,
                views,
                R.color.widget_text,
                R.color.widget_text_light,
                R.id.place,
                R.id.beside_temperature,
                R.id.message,
                R.id.temperature,
            )
            for ((arrow, picture) in ARROWS) {
                look.paintImage(
                    context,
                    views,
                    arrow,
                    { Icon.createWithResource(context, picture) },
                    R.color.widget_day,
                    R.color.widget_day_light,
                )
            }
            showButtons(context, store, look, views, isRefreshing)
            val forecast = store.shownForecast
            val days = forecast?.weather?.daysFrom(now, store.daysShown).orEmpty()
            val hasWeather = forecast != null && days.isNotEmpty()
            look.paintBackground(context, views, if (hasWeather) forecast.weatherAt(now) else null, now)
            // All of them every time: the launcher redraws the widget it already shows, which keeps what isn't set.
            val hasOtherPlaces = store.places.size > 1
            views.setVisible(R.id.next_place, hasOtherPlaces)
            views.setVisible(R.id.top, hasWeather || hasOtherPlaces)
            views.setVisible(R.id.weather, hasWeather)
            views.setVisible(R.id.message, !hasWeather)
            val timeline =
                if (hasWeather && showsHours) {
                    forecast.weather.timelineFrom(
                        now,
                        store.hoursShown,
                        store.hourStep,
                        store.showsSunTimes,
                    )
                } else {
                    emptyList()
                }
            views.setVisible(R.id.hours_line, timeline.isNotEmpty())
            views.setVisible(R.id.top_buttons_hours, timeline.isNotEmpty())
            val shown = store.shown

            fun showPlace(name: String) {
                val text = if (hasOtherPlaces) context.getString(R.string.place_of_several, name) else name
                look.setText(context, views, R.id.place, text)
            }
            if (forecast == null || days.isEmpty()) {
                showPlace(shown?.name.orEmpty())
                views.setVisible(R.id.beside, false)
                val choosePlace = shown == null && !store.followsPhone
                look.setText(
                    context,
                    views,
                    R.id.message,
                    context.getText(if (choosePlace) R.string.tap_to_choose_place else R.string.no_weather_yet),
                )
                return views
            }

            val staleAfter = store.refreshEvery + REFRESH_MARGIN
            val isCurrent = Duration.between(forecast.fetchedAt, now) < staleAfter
            showPlace(placeLine(context, forecast, isCurrent, now))

            val unit = store.temperatureUnit
            val weather = forecast.weatherAt(now)
            look.setIcon(context, views, R.id.icon, weather.condition, weather.currentMoon(now))
            val temperature = context.getString(R.string.degrees, unit.degrees(weather.temperature))
            look.setText(context, views, R.id.temperature, temperature)
            val temperatureWidth = widthOf(temperature, TEMPERATURE_WEIGHT, "sans-serif-light") * WIDTH_MARGIN
            views.setImageViewBitmap(R.id.temperature_width, emptyPicture(temperatureWidth, TEMPERATURE_WIDTH_WEIGHT))
            val warnings = store.warningsFrom(now, shown?.favoriteId)
            val highlights =
                if (warnings.isEmpty()) {
                    weather.highlights(context, now, unit).take(MAX_HIGHLIGHTS).joinToString(" · ")
                } else {
                    warningLine(context, warnings, now, weather.zone)
                }
            if (warnings.isEmpty()) {
                look.paintTexts(context, views, R.color.widget_day, R.color.widget_day_light, R.id.highlights)
            } else {
                look.paintTexts(context, views, R.color.widget_warning, R.color.widget_warning_light, R.id.highlights)
            }
            look.setText(context, views, R.id.highlights, highlights)
            views.setVisible(R.id.highlights_line, highlights.isNotEmpty())
            val isShort = widthOf(highlights, HIGHLIGHTS_WEIGHT) <= ICON_WEIGHT + temperatureWidth
            views.setVisible(R.id.highlights_end, isShort)
            val side = if (isShort) Gravity.CENTER_HORIZONTAL else Gravity.START
            views.setInt(R.id.highlights, "setGravity", side or Gravity.CENTER_VERTICAL)

            val beside = store.shownBeside
            val besideWeather = beside?.let { store.forecastOf(it.id) }?.takeIf { it.covers(now) }?.weatherAt(now)
            views.setVisible(R.id.beside, besideWeather != null)
            if (besideWeather != null) {
                val degrees = unit.degrees(besideWeather.temperature)
                val besideText = context.getString(R.string.place_temperature, beside.name, degrees)
                look.setText(context, views, R.id.beside_temperature, besideText)
                look.setIcon(context, views, R.id.beside_icon, besideWeather.condition, besideWeather.currentMoon(now))
            }

            val dayLine = days.lineFrom(start.day, store.daysPerLine)
            val hourLine = timeline.lineFrom(start.hour, store.hoursPerLine)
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
            dayLine.shown.forEach { day ->
                // Also before the first, which stands beside the current weather.
                views.addGaps(context, R.id.days, gapsFor(DAYS_WIDTH, dayLine.shown.size, dayLine.shown.size))
                val column = drawDay(context, look, day, weather.moonAt(now), unit)
                if (showsChance) column.showChance(context, look, R.string.percent, day.chanceOfRain)
                views.addView(R.id.days, column)
            }
            showArrow(R.id.earlier_days, R.id.earlier_days_room, dayLine.earlier?.let { shownStart.copy(day = it) })
            showArrow(R.id.later_days, R.id.later_days_room, dayLine.later?.let { shownStart.copy(day = it) })

            // Where the chance of rain goes, a sunset has its name. Level on every part of the timeline.
            val hasChanceRow = showsChance || timeline.any { it is SunEvent }
            showTimeline(context, look, views, weather, hourLine.shown, store, hasChanceRow)
            showArrow(R.id.earlier_hours, R.id.earlier_hours_room, hourLine.earlier?.let { shownStart.copy(hour = it) })
            showArrow(R.id.later_hours, R.id.later_hours_room, hourLine.later?.let { shownStart.copy(hour = it) })
            return views
        }

        private fun showButtons(
            context: Context,
            store: WeatherStore,
            look: WidgetLook,
            views: RemoteViews,
            isRefreshing: Boolean,
        ) {
            fun paint(
                button: RemoteViews,
                sign: Int,
                picture: Int,
            ) = look.paintImage(
                context,
                button,
                sign,
                { Icon.createWithResource(context, picture) },
                R.color.widget_day,
                R.color.widget_day_light,
            )
            views.setVisible(R.id.refresh, store.showsRefreshButton)
            views.setVisible(R.id.refresh_room, store.showsRefreshButton)
            views.removeAllViews(R.id.refresh_box)
            if (store.showsRefreshButton) {
                val layout = if (isRefreshing) R.layout.refresh_turning else R.layout.refresh_still
                val sign = RemoteViews(context.packageName, layout)
                paint(sign, R.id.refresh_sign, R.drawable.refresh)
                // Begins at once, and not only after the first round.
                if (isRefreshing) sign.setDisplayedChild(R.id.refresh_movement, 0)
                views.addView(R.id.refresh_box, sign)
            }
            views.setVisible(R.id.open_settings, store.showsSettingsButton)
            views.setVisible(R.id.settings_room, store.showsSettingsButton)
            if (store.showsSettingsButton) paint(views, R.id.settings_sign, R.drawable.settings)
        }

        /** Fills the line of hours with [shown]. */
        private fun showTimeline(
            context: Context,
            look: WidgetLook,
            views: RemoteViews,
            weather: Weather,
            shown: List<Moment>,
            store: WeatherStore,
            hasChanceRow: Boolean,
        ) {
            views.removeAllViews(R.id.hours)
            if (shown.isEmpty()) return
            val unit = store.temperatureUnit
            val hasLine = store.showsTemperatureLine && shown.any { it is Hour }
            val isColored = hasLine && store.colorsLineByWeather
            val hasIcons = store.showsHourIcons || !isColored
            val colors = store.lineColors
            val gaps = if (shown.size == 1) 0 else gapsFor(HOURS_WIDTH, shown.size, shown.size - 1)
            val curve =
                TemperatureCurve(
                    shown.map { moment ->
                        (moment as? Hour)?.let {
                            val degrees = unit.degrees(it.temperature)
                            if (isColored) {
                                val condition = weather.shownDuring(it)
                                val color = colors.getValue(LineColor.of(condition, it.isDay))
                                val strength = LineColor.strengthOf(condition, it.chanceOfRain)
                                TemperatureCurve.Point(degrees, color, strength)
                            } else {
                                TemperatureCurve.Point(degrees, context.getColor(R.color.widget_curve))
                            }
                        }
                    },
                )
            shown.forEachIndexed { index, moment ->
                if (index > 0) views.addGaps(context, R.id.hours, gaps)
                val column = newHour(context, look)
                val date = moment.time.toLocalDate()
                val isSameDay = index > 0 && shown[index - 1].time.toLocalDate() == date
                look.setText(context, column, R.id.day, if (isSameDay) "" else date.weekdayText())
                column.setVisible(R.id.chance, hasChanceRow)
                column.setVisible(R.id.icon, hasIcons)
                when (moment) {
                    is SunEvent -> {
                        column.showSun(context, look, moment, hasIcons)
                    }

                    is Hour -> {
                        column.showHour(context, look, moment, weather, unit, hasIcons)
                        if (hasLine) {
                            column.setVisible(R.id.dot, true)
                            column.lowerBy(curve.depthOf(unit.degrees(moment.temperature)))
                        } else {
                            // Level and larger, in the room that the line leaves.
                            column.setFloat(R.id.temperature_box, "setWeightSum", TEMPERATURE_WEIGHTS_WITHOUT_LINE)
                            column.lowerBy(DEPTH_WITHOUT_LINE)
                        }
                        // Beside an umbrella, the number would get too small in a narrow column.
                        val hasRoom = shown.size * COLUMN_WIDTH <= HOURS_WIDTH
                        val format = if (hasRoom) R.string.umbrella_percent else R.string.percent
                        if (store.showsChanceOfRain) column.showChance(context, look, format, moment.chanceOfRain)
                    }
                }
                views.addView(R.id.hours, column)
            }
            views.setVisible(R.id.curve_icon_room, hasIcons)
            views.setVisible(R.id.curve_chance_room, hasChanceRow)
            views.setVisible(R.id.curve, hasLine)
            if (!hasLine) return
            val thickness = if (hasIcons) LINE_THICKNESS else LINE_THICKNESS_WITHOUT_ICONS
            look.setPicture(context, views, R.id.curve) { isOnLight ->
                Icon.createWithBitmap(curve.draw(context, HOURS_WIDTH, thickness, COLUMN_WEIGHT, gaps, isOnLight))
            }
        }

        /** How wide [text] is in a line [height] high, both in the weights that widget.xml shares its height out by. */
        private fun widthOf(
            text: String,
            height: Float,
            fontFamily: String = "sans-serif",
        ): Float {
            val paint = Paint().apply { typeface = Typeface.create(fontFamily, Typeface.NORMAL) }
            // Large, to measure finely.
            paint.textSize = 100f
            return paint.measureText(text) / paint.fontMetrics.run { descent - ascent } * height
        }

        /** An empty picture of these proportions. */
        private fun emptyPicture(
            width: Float,
            height: Float,
        ): Bitmap {
            val scale = 4
            return Bitmap.createBitmap(ceil(width * scale).toInt(), (height * scale).toInt(), Bitmap.Config.ALPHA_8)
        }

        /**
         * The worst one, and how many others there are. It says when that ends, unless the line gets too long to read, or
         * it hasn't started: with its end alone, it would read as if it had.
         */
        private fun warningLine(
            context: Context,
            warnings: List<Warning>,
            now: Instant,
            zone: ZoneId,
        ): String {
            val worst = warnings.first()
            val others = warnings.distinctBy(Warning::title).size - 1

            fun lineOf(title: String): String {
                val line = context.getString(R.string.warning_line, title)
                return if (others == 0) line else "$line +$others"
            }
            val line = lineOf(worst.titleUntilEnd(context, now, zone))
            val saysEnd = worst.start <= now && widthOf(line, HIGHLIGHTS_WEIGHT) <= MAX_WARNING_WIDTH
            return if (saysEnd) line else lineOf(worst.title)
        }

        /** In dp, how high the widget is meant to be. */
        fun designHeight(context: Context): Float =
            DESIGN_HEIGHT + if (WeatherStore(context).hoursShown > 0) HOURS_LINE_HEIGHT else 0f

        /**
         * How many gaps belong in each of the [places] between the [count] columns of a line. The fewer columns, the more:
         * so each stays as narrow as its texts, and the one at the side reaches it while everything in it is centered.
         */
        private fun gapsFor(
            width: Float,
            count: Int,
            places: Int,
        ): Int = (COLUMN_WEIGHT * (width / COLUMN_WIDTH - count) / places).roundToInt().coerceAtLeast(0)

        private fun RemoteViews.addGaps(
            context: Context,
            line: Int,
            count: Int,
        ) = repeat(count) { addView(line, RemoteViews(context.packageName, R.layout.widget_gap)) }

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

        /** An unknown [percent] keeps its place empty, so that the columns stay level. */
        private fun RemoteViews.showChance(
            context: Context,
            look: WidgetLook,
            format: Int,
            percent: Int?,
        ) {
            look.setText(context, this, R.id.chance, percent?.let { context.getString(format, it) }.orEmpty())
            setVisible(R.id.chance, true)
        }

        private fun newHour(
            context: Context,
            look: WidgetLook,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_hour)
            paintColumn(context, look, views)
            look.paintTexts(context, views, R.color.widget_day, R.color.widget_day_light, R.id.day)
            look.paintImage(
                context,
                views,
                R.id.dot,
                { Icon.createWithResource(context, R.drawable.curve_dot) },
                R.color.widget_text,
                R.color.widget_text_light,
            )
            return views
        }

        /** What a day and an hour have in common. */
        private fun paintColumn(
            context: Context,
            look: WidgetLook,
            views: RemoteViews,
        ) {
            val texts = intArrayOf(R.id.time, R.id.temperatures)
            look.paintTexts(context, views, R.color.widget_text, R.color.widget_text_light, *texts)
            look.paintTexts(context, views, R.color.widget_chance, R.color.widget_chance_light, R.id.chance)
        }

        private fun drawDay(
            context: Context,
            look: WidgetLook,
            day: Day,
            moon: Moon,
            unit: TemperatureUnit,
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_column)
            paintColumn(context, look, views)
            look.setText(
                context,
                views,
                R.id.time,
                if (day.isNight) context.getText(R.string.night) else day.date.weekdayText(),
            )
            look.setIcon(context, views, R.id.icon, day.condition, moon.takeIf { day.isNight })
            look.setText(context, views, R.id.temperatures, highLow(context, day, unit))
            views.setOnClickPendingIntent(R.id.column, DayActivity.open(context, day))
            return views
        }

        private fun RemoteViews.showHour(
            context: Context,
            look: WidgetLook,
            hour: Hour,
            weather: Weather,
            unit: TemperatureUnit,
            hasIcon: Boolean,
        ) {
            val time = hour.time.hourText(context)
            look.setText(context, this, R.id.time, time)
            val condition = weather.shownDuring(hour)
            if (hasIcon) {
                look.setIcon(context, this, R.id.icon, condition, weather.moonDuring(hour))
            } else {
                // For someone who can't see the line's color.
                setContentDescription(R.id.time, "$time, ${context.getText(condition.label)}")
            }
            look.setText(
                context,
                this,
                R.id.temperatures,
                context.getString(R.string.degrees, unit.degrees(hour.temperature)),
            )
        }

        private fun RemoteViews.showSun(
            context: Context,
            look: WidgetLook,
            event: SunEvent,
            hasIcon: Boolean,
        ) {
            look.setText(context, this, R.id.time, event.time.toLocalTime().minuteText(context))
            if (hasIcon) look.setSunIcon(context, this, R.id.icon, event.isSunrise)
            val label = if (event.isSunrise) R.string.sunrise_label else R.string.sunset_label
            look.setText(context, this, R.id.chance, context.getText(label))
            look.paintTexts(context, this, R.color.widget_day, R.color.widget_day_light, R.id.chance)
        }

        private fun RemoteViews.lowerBy(depth: Int) =
            LOWERING.forEach { (space, height) -> setVisible(space, depth and height != 0) }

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
            now: Instant,
        ): String {
            if (isCurrent) return forecast.placeName
            val time = DateFormat.getTimeFormat(context).format(Date.from(forecast.fetchedAt))
            val phone = ZoneId.systemDefault()
            val date = forecast.fetchedAt.atZone(phone).toLocalDate()
            val whenFetched =
                when (ChronoUnit.DAYS.between(date, now.atZone(phone).toLocalDate())) {
                    0L -> {
                        time
                    }

                    in 1L..6L -> {
                        "${date.weekdayText()} $time"
                    }

                    else -> {
                        DateTimeFormatter
                            .ofPattern(
                                DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMd"),
                            ).format(date)
                    }
                }
            return context.getString(R.string.place_at_time, forecast.placeName, whenFetched)
        }

        private fun RemoteViews.setVisible(
            id: Int,
            visible: Boolean,
        ) = setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)
    }
}
