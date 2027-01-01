package vu.linh.weather

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.format.DateFormat
import android.text.style.RelativeSizeSpan
import android.text.style.TypefaceSpan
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

/** In dp, the height widget.xml is drawn for, and what the hours add. */
private const val DESIGN_HEIGHT = 118f
private const val HOURS_LINE_HEIGHT = 102f

/** The weights that widget.xml shares out to a line of days, for 58 of them: more of its height with a chance of rain. */
private const val DAYS_WEIGHTS = 90f
private const val DAYS_WEIGHTS_WITH_CHANCE = 74f

/** In dp, on a usual phone. */
private const val PHONE_WIDTH = 384f

/** In dp, at both sides of the lines together, and what widget.xml gives the days of the rest. */
private const val SIDES = 36f
private const val DAYS_SHARE = 0.58f

/** In dp, just wide enough for the texts of a column. */
private const val COLUMN_WIDTH = 48f

/** In dp, where a device lets the widget be as wide as it needs. A high beside a low is wider than the rest. */
private const val ROOMY_DAY_WIDTH = 62f
private const val ROOMY_HOUR_WIDTH = 58f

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

/** What the widget shows, the same on every device. */
object WidgetDrawing {
    /** In dp. In a lower widget, a line of hours would leave everything too small to read. */
    const val MIN_HEIGHT_WITH_HOURS = 150f

    /**
     * The widget, showing what [WeatherStore] holds. It fits itself to the space it gets.
     *
     * [start] says which days and hours come first. While [isRefreshing], the refresh button turns, and a place without
     * weather says that it loads. Without [showsHours], the line of hours is left out, also if the person wants it.
     * [width] is about how wide it is, in dp, and decides how the columns share it. [clock] is the view [R.id.clock], on
     * a device that has one, and goes where the person wants it. [onDay] gets the view of each day, and [onArrow] that
     * of each arrow with what it leads to.
     */
    fun draw(
        context: Context,
        now: Instant = Instant.now(),
        start: Start = Start(),
        isRefreshing: Boolean = false,
        showsHours: Boolean = true,
        look: WidgetLook = WeatherStore(context).look,
        width: Float = PHONE_WIDTH,
        clock: RemoteViews? = null,
        onDay: RemoteViews.(column: Int, day: Day) -> Unit = { _, _ -> },
        onArrow: RemoteViews.(arrow: Int, next: Start) -> Unit = { _, _ -> },
    ): RemoteViews =
        WidgetPainter(context, now, look, width - SIDES).draw(start, isRefreshing, showsHours, clock, onDay, onArrow)

    /** In dp, how high the widget is meant to be. */
    fun designHeight(context: Context): Float =
        DESIGN_HEIGHT + if (WeatherStore(context).hoursShown > 0) HOURS_LINE_HEIGHT else 0f

    /** In dp, how wide the widget has to be for all that the person wants on its lines. */
    fun roomyWidth(context: Context): Float {
        val store = WeatherStore(context)
        val days = minOf(store.daysPerLine, store.daysShown) * ROOMY_DAY_WIDTH / DAYS_SHARE
        val hours = minOf(store.hoursPerLine, store.hoursShown) * ROOMY_HOUR_WIDTH
        return SIDES + maxOf(days, hours)
    }
}

/** Draws the widget as of [now]. Its lines are [width] wide, in dp. */
private class WidgetPainter(
    private val context: Context,
    private val now: Instant,
    private val look: WidgetLook,
    private val width: Float,
) {
    private val store = WeatherStore(context)
    private val unit = store.temperatureUnit
    private val views = newViews(R.layout.widget)

    fun draw(
        start: Start,
        isRefreshing: Boolean,
        showsHours: Boolean,
        clock: RemoteViews?,
        onDay: RemoteViews.(column: Int, day: Day) -> Unit,
        onArrow: RemoteViews.(arrow: Int, next: Start) -> Unit,
    ): RemoteViews {
        views.paint(Ink.STRONG, R.id.place, R.id.beside_temperature, R.id.message, R.id.temperature)
        showButtons(isRefreshing)
        val clockPlace = if (clock == null) ClockPlace.OFF else store.clockPlace
        showClock(clock, clockPlace)
        val forecast = store.shownForecast
        val days = forecast?.weather?.daysFrom(now, store.daysShown).orEmpty()
        val weather = if (days.isEmpty()) null else forecast?.weatherAt(now)
        look.paintBackground(context, views, weather, now)
        // All of them every time: the launcher redraws the widget it already shows, which keeps what isn't set.
        val shown = store.shown
        val hasOtherPlaces = store.places.size > 1
        views.setVisible(hasOtherPlaces, R.id.next_place)
        views.setVisible(weather != null, R.id.weather)
        views.setVisible(weather == null, R.id.message)
        val timeline =
            if (weather == null || !showsHours) {
                emptyList()
            } else {
                weather.timelineFrom(now, store.hoursShown, store.hourStep, store.showsSunTimes)
            }
        views.setVisible(timeline.isNotEmpty(), R.id.hours_line, R.id.top_buttons_hours)

        fun showPlace(name: String) {
            val text = if (hasOtherPlaces) context.getString(R.string.place_of_several, name) else name
            views.setText(R.id.place, text)
        }
        if (forecast == null || weather == null) {
            showPlace(shown?.name.orEmpty())
            views.setVisible(hasOtherPlaces || clockPlace != ClockPlace.OFF, R.id.top)
            views.setVisible(false, R.id.beside)
            views.setText(R.id.message, messageFor(shown, isRefreshing))
            return views
        }

        val isCurrent = Duration.between(forecast.fetchedAt, now) < store.refreshEvery + REFRESH_MARGIN
        // Until its own weather is there, the name says whose this is.
        val isOfFavorite = store.isOnlyAtFavorite && forecast.placeName == shown?.name
        val hidesPlace = store.hidesOnlyPlace && isOfFavorite && isCurrent
        showPlace(if (hidesPlace) "" else placeLine(forecast, isCurrent))
        showCurrent(weather, store.warningsFrom(now, shown?.favoriteId))
        val showsBeside = clockPlace != ClockPlace.TOP_RIGHT && showBeside()
        views.setVisible(showsBeside, R.id.beside)
        if (showsBeside) views.setVisible(false, R.id.clock_corner_box)
        // Its room goes to the others once it is empty.
        val hasMoreAtTop =
            showsBeside || clockPlace != ClockPlace.OFF || store.showsRefreshButton || store.showsSettingsButton
        views.setVisible(!hidesPlace || hasMoreAtTop, R.id.top)

        val dayLine = days.lineFrom(start.day, store.daysPerLine)
        val hourLine = timeline.lineFrom(start.hour, store.hoursPerLine)
        val shownStart = Start(dayLine.first, hourLine.first)

        fun showArrow(
            arrow: Int,
            room: Int,
            picture: Int,
            next: Start?,
        ) {
            // One that leads nowhere is hidden.
            views.setVisible(next != null, arrow, room)
            if (next == null) return
            views.paintImage(arrow, picture, Ink.SOFT)
            views.onArrow(arrow, next)
        }

        fun showArrows(
            line: Line<*>,
            earlier: Int,
            earlierRoom: Int,
            later: Int,
            laterRoom: Int,
            startAt: (Int) -> Start,
        ) {
            showArrow(earlier, earlierRoom, R.drawable.earlier, line.earlier?.let(startAt))
            showArrow(later, laterRoom, R.drawable.later, line.later?.let(startAt))
        }
        showArrows(dayLine, R.id.earlier_days, R.id.earlier_days_room, R.id.later_days, R.id.later_days_room) {
            shownStart.copy(day = it)
        }
        showArrows(hourLine, R.id.earlier_hours, R.id.earlier_hours_room, R.id.later_hours, R.id.later_hours_room) {
            shownStart.copy(hour = it)
        }

        showDays(dayLine.shown, weather.moonAt(now), onDay)
        // Where the chance of rain goes, a sunset has its name. Level on every part of the timeline.
        val hasChanceRow = store.showsChanceOfRain || timeline.any { it is SunEvent }
        showTimeline(weather, hourLine.shown, hasChanceRow)
        return views
    }

    /** What stands in the place of the weather while there is none. */
    private fun messageFor(
        shown: WidgetPlace?,
        isRefreshing: Boolean,
    ): String =
        when {
            shown != null && isRefreshing -> context.getString(R.string.loading_weather, shown.name)
            shown != null || store.followsPhone -> context.getString(R.string.no_weather_yet)
            else -> context.getString(R.string.tap_to_choose_place)
        }

    /** Shows the weather there is now, and below it the [warnings] or else what is unusual about it. */
    private fun showCurrent(
        weather: Weather,
        warnings: List<Warning>,
    ) {
        views.setIcon(R.id.icon, weather.condition, weather.currentMoon(now))
        val temperature = degreesText(weather.temperature)
        views.setText(R.id.temperature, temperature)
        val temperatureWidth = widthOf(temperature, TEMPERATURE_WEIGHT, "sans-serif-light") * WIDTH_MARGIN
        views.setImageViewBitmap(R.id.temperature_width, emptyPicture(temperatureWidth, TEMPERATURE_WIDTH_WEIGHT))
        val highlights =
            if (warnings.isEmpty()) {
                views.paint(Ink.SOFT, R.id.highlights)
                weather.highlights(context, now, unit).take(MAX_HIGHLIGHTS).joinToString(" · ")
            } else {
                views.paint(Ink.WARNING, R.id.highlights)
                warningLine(warnings, weather.zone)
            }
        views.setText(R.id.highlights, highlights)
        views.setVisible(highlights.isNotEmpty(), R.id.highlights_line)
        val isShort = widthOf(highlights, HIGHLIGHTS_WEIGHT) <= ICON_WEIGHT + temperatureWidth
        views.setVisible(isShort, R.id.highlights_end)
        val side = if (isShort) Gravity.CENTER_HORIZONTAL else Gravity.START
        views.setInt(R.id.highlights, "setGravity", side or Gravity.CENTER_VERTICAL)
    }

    /** Fills the top right with the weather at a favorite. False when the person wants none there now, or it isn't known. */
    private fun showBeside(): Boolean {
        val favorite = store.shownBeside ?: return false
        val weather = store.forecastOf(favorite.id)?.takeIf { it.covers(now) }?.weatherAt(now) ?: return false
        val degrees = unit.degrees(weather.temperature)
        val text = context.getString(R.string.place_temperature, favorite.name, degrees)
        views.setText(R.id.beside_temperature, text)
        views.setIcon(R.id.beside_icon, weather.condition, weather.currentMoon(now))
        return true
    }

    /** Fills the line of days with [shown]. */
    private fun showDays(
        shown: List<Day>,
        moon: Moon,
        onDay: RemoteViews.(column: Int, day: Day) -> Unit,
    ) {
        val showsChance = store.showsChanceOfRain
        views.setFloat(R.id.days_box, "setWeightSum", if (showsChance) DAYS_WEIGHTS_WITH_CHANCE else DAYS_WEIGHTS)
        views.removeAllViews(R.id.days)
        for (day in shown) {
            // Also before the first, which stands beside the current weather.
            views.addGaps(R.id.days, gapsFor(width * DAYS_SHARE, shown.size, shown.size))
            val column = newDay(day, moon)
            column.onDay(R.id.column, day)
            if (showsChance) column.showChance(R.string.percent, day.chanceOfRain)
            views.addView(R.id.days, column)
        }
    }

    private fun showClock(
        clock: RemoteViews?,
        place: ClockPlace,
    ) {
        val isInMiddle = place == ClockPlace.MIDDLE
        val isInCorner = place == ClockPlace.TOP_RIGHT
        views.setVisible(isInMiddle, R.id.clock_middle_box, R.id.open_clock_middle)
        // Beside a clock in the middle, it is an empty room, until a favorite's weather takes that.
        views.setVisible(isInMiddle || isInCorner, R.id.clock_corner_box)
        views.setVisible(isInCorner, R.id.open_clock_corner)
        views.removeAllViews(R.id.clock_middle_box)
        views.removeAllViews(R.id.clock_corner_box)
        if (clock == null || place == ClockPlace.OFF) return
        clock.paint(Ink.STRONG, R.id.clock)
        val side = if (isInMiddle) Gravity.CENTER_HORIZONTAL else Gravity.END
        clock.setInt(R.id.clock, "setGravity", side or Gravity.CENTER_VERTICAL)
        views.addView(if (isInMiddle) R.id.clock_middle_box else R.id.clock_corner_box, clock)
    }

    private fun showButtons(isRefreshing: Boolean) {
        views.setVisible(store.showsRefreshButton, R.id.refresh, R.id.refresh_room)
        views.removeAllViews(R.id.refresh_box)
        if (store.showsRefreshButton) {
            val sign = newViews(if (isRefreshing) R.layout.refresh_turning else R.layout.refresh_still)
            sign.paintImage(R.id.refresh_sign, R.drawable.refresh, Ink.SOFT)
            // Begins at once, and not only after the first round.
            if (isRefreshing) sign.setDisplayedChild(R.id.refresh_movement, 0)
            views.addView(R.id.refresh_box, sign)
        }
        views.setVisible(store.showsSettingsButton, R.id.open_settings, R.id.settings_room)
        if (store.showsSettingsButton) views.paintImage(R.id.settings_sign, R.drawable.settings, Ink.SOFT)
    }

    /** Fills the line of hours with [shown]. */
    private fun showTimeline(
        weather: Weather,
        shown: List<Moment>,
        hasChanceRow: Boolean,
    ) {
        views.removeAllViews(R.id.hours)
        if (shown.isEmpty()) return
        val hasLine = store.showsTemperatureLine && shown.any { it is Hour }
        val isColored = hasLine && store.colorsLineByWeather
        val hasIcons = store.showsHourIcons || !isColored
        val gaps = if (shown.size == 1) 0 else gapsFor(width, shown.size, shown.size - 1)
        val curve = curveThrough(weather, shown, isColored)
        shown.forEachIndexed { index, moment ->
            if (index > 0) views.addGaps(R.id.hours, gaps)
            val column = newHour()
            val date = moment.time.toLocalDate()
            val isSameDay = index > 0 && shown[index - 1].time.toLocalDate() == date
            column.setText(R.id.day, if (isSameDay) "" else date.weekdayText())
            column.setVisible(hasChanceRow, R.id.chance)
            column.setVisible(hasIcons, R.id.icon)
            when (moment) {
                is SunEvent -> {
                    column.showSun(moment, hasIcons)
                }

                is Hour -> {
                    column.showHour(moment, weather, hasIcons)
                    if (hasLine) {
                        column.setVisible(true, R.id.dot)
                        column.lowerBy(curve.depthOf(unit.degrees(moment.temperature)))
                    } else {
                        // Level and larger, in the room that the line leaves.
                        column.setFloat(R.id.temperature_box, "setWeightSum", TEMPERATURE_WEIGHTS_WITHOUT_LINE)
                        column.lowerBy(DEPTH_WITHOUT_LINE)
                    }
                    // Beside an umbrella, the number would get too small in a narrow column.
                    val hasRoom = shown.size * COLUMN_WIDTH <= width
                    val format = if (hasRoom) R.string.umbrella_percent else R.string.percent
                    if (store.showsChanceOfRain) column.showChance(format, moment.chanceOfRain)
                }
            }
            views.addView(R.id.hours, column)
        }
        views.setVisible(hasIcons, R.id.curve_icon_room)
        views.setVisible(hasChanceRow, R.id.curve_chance_room)
        views.setVisible(hasLine, R.id.curve)
        if (!hasLine) return
        val thickness = if (hasIcons) LINE_THICKNESS else LINE_THICKNESS_WITHOUT_ICONS
        look.setPicture(context, views, R.id.curve) { isOnLight ->
            Icon.createWithBitmap(curve.draw(context, width, thickness, COLUMN_WEIGHT, gaps, isOnLight))
        }
    }

    /** Through the temperatures of [shown], with the colors of their weather if it [isColored]. */
    private fun curveThrough(
        weather: Weather,
        shown: List<Moment>,
        isColored: Boolean,
    ): TemperatureCurve {
        val colors = store.lineColors
        val hotFrom = store.hotFrom
        val plain = context.getColor(R.color.widget_curve)
        return TemperatureCurve(
            shown.map { moment ->
                if (moment !is Hour) return@map null
                val degrees = unit.degrees(moment.temperature)
                if (!isColored) return@map TemperatureCurve.Point(degrees, plain)
                val condition = weather.shownDuring(moment)
                val color = LineColor.colorOf(colors, condition, moment.isDay, degrees, unit, hotFrom)
                TemperatureCurve.Point(degrees, color, LineColor.strengthOf(condition, moment.chanceOfRain))
            },
        )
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
        warnings: List<Warning>,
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
        line: Int,
        count: Int,
    ) = repeat(count) { addView(line, newViews(R.layout.widget_gap)) }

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

    /** One of 0% or unknown keeps its place empty, so that the columns stay level. */
    private fun RemoteViews.showChance(
        format: Int,
        percent: Int?,
    ) {
        setText(R.id.chance, chanceText(context, percent, format))
        setVisible(true, R.id.chance)
    }

    private fun newHour(): RemoteViews =
        newColumn(R.layout.widget_hour).apply {
            paint(Ink.SOFT, R.id.day)
            paintImage(R.id.dot, R.drawable.curve_dot, Ink.STRONG)
        }

    /** What a day and an hour have in common. */
    private fun newColumn(layout: Int): RemoteViews =
        newViews(layout).apply {
            paint(Ink.STRONG, R.id.time, R.id.temperatures)
            paint(Ink.CHANCE, R.id.chance)
        }

    private fun newDay(
        day: Day,
        moon: Moon,
    ): RemoteViews =
        newColumn(R.layout.widget_column).apply {
            setText(R.id.time, if (day.isNight) context.getText(R.string.night) else day.date.weekdayText())
            setIcon(R.id.icon, day.condition, moon.takeIf { day.isNight })
            setText(R.id.temperatures, highLow(day))
        }

    private fun RemoteViews.showHour(
        hour: Hour,
        weather: Weather,
        hasIcon: Boolean,
    ) {
        val time = hour.time.hourText(context)
        setText(R.id.time, time)
        val condition = weather.shownDuring(hour)
        if (hasIcon) {
            setIcon(R.id.icon, condition, weather.moonDuring(hour))
        } else {
            // For someone who can't see the line's color.
            setContentDescription(R.id.time, "$time, ${context.getText(condition.label)}")
        }
        setText(R.id.temperatures, degreesText(hour.temperature))
    }

    private fun RemoteViews.showSun(
        event: SunEvent,
        hasIcon: Boolean,
    ) {
        setText(R.id.time, event.time.toLocalTime().minuteText(context))
        if (hasIcon) look.setSunIcon(context, this, R.id.icon, event.isSunrise)
        val label = if (event.isSunrise) R.string.sunrise_label else R.string.sunset_label
        setText(R.id.chance, context.getText(label))
        paint(Ink.SOFT, R.id.chance)
    }

    private fun RemoteViews.lowerBy(depth: Int) =
        LOWERING.forEach { (space, height) -> setVisible(depth and height != 0, space) }

    private fun degreesText(celsius: Double): String = context.getString(R.string.degrees, unit.degrees(celsius))

    /** The high, then the low, smaller and lighter. One text, so that both shrink together to fit. */
    private fun highLow(day: Day): CharSequence {
        val text = SpannableStringBuilder(degreesText(day.high))
        val lowStart = text.length
        text.append(degreesText(day.low))
        for (span in listOf(RelativeSizeSpan(0.8f), TypefaceSpan("sans-serif-light"))) {
            text.setSpan(span, lowStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return text
    }

    /** The place, and once the current weather is no longer current, the time it is from. */
    private fun placeLine(
        forecast: Forecast,
        isCurrent: Boolean,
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

    private fun newViews(layout: Int) = RemoteViews(context.packageName, layout)

    private fun RemoteViews.setText(
        id: Int,
        text: CharSequence,
    ) = look.setText(context, this, id, text)

    private fun RemoteViews.setIcon(
        id: Int,
        condition: Condition,
        moon: Moon?,
    ) = look.setIcon(context, this, id, condition, moon)

    private fun RemoteViews.paint(
        ink: Ink,
        vararg ids: Int,
    ) = look.paintTexts(context, this, ink, *ids)

    private fun RemoteViews.paintImage(
        id: Int,
        picture: Int,
        ink: Ink,
    ) = look.paintImage(context, this, id, picture, ink)
}

/** Shows the views [ids] or takes them out. */
fun RemoteViews.setVisible(
    isVisible: Boolean,
    vararg ids: Int,
) = ids.forEach { setViewVisibility(it, if (isVisible) View.VISIBLE else View.GONE) }
