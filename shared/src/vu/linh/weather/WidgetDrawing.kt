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

/** What the widget shows, the same on every device. */
object WidgetDrawing {
    /** In dp. In a lower widget, a line of hours would leave everything too small to read. */
    const val MIN_HEIGHT_WITH_HOURS = 150f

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
    ): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget)
        val store = WeatherStore(context)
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
        val clockPlace = if (clock == null) ClockPlace.OFF else store.clockPlace
        showClock(context, look, views, clock, clockPlace)
        val forecast = store.shownForecast
        val days = forecast?.weather?.daysFrom(now, store.daysShown).orEmpty()
        val weather = if (days.isEmpty()) null else forecast?.weatherAt(now)
        look.paintBackground(context, views, weather, now)
        // All of them every time: the launcher redraws the widget it already shows, which keeps what isn't set.
        val shown = store.shown
        val hasOtherPlaces = store.places.size > 1
        views.setVisible(R.id.next_place, hasOtherPlaces)
        views.setVisible(R.id.weather, weather != null)
        views.setVisible(R.id.message, weather == null)
        val timeline =
            if (weather == null || !showsHours) {
                emptyList()
            } else {
                weather.timelineFrom(now, store.hoursShown, store.hourStep, store.showsSunTimes)
            }
        views.setVisible(R.id.hours_line, timeline.isNotEmpty())
        views.setVisible(R.id.top_buttons_hours, timeline.isNotEmpty())

        fun showPlace(name: String) {
            val text = if (hasOtherPlaces) context.getString(R.string.place_of_several, name) else name
            look.setText(context, views, R.id.place, text)
        }
        if (forecast == null || weather == null) {
            showPlace(shown?.name.orEmpty())
            views.setVisible(R.id.top, hasOtherPlaces || clockPlace != ClockPlace.OFF)
            views.setVisible(R.id.beside, false)
            look.setText(context, views, R.id.message, messageFor(context, store, shown, isRefreshing))
            return views
        }

        val isCurrent = Duration.between(forecast.fetchedAt, now) < store.refreshEvery + REFRESH_MARGIN
        // Until its own weather is there, the name says whose this is.
        val isOfFavorite = store.isOnlyAtFavorite && forecast.placeName == shown?.name
        val hidesPlace = store.hidesOnlyPlace && isOfFavorite && isCurrent
        showPlace(if (hidesPlace) "" else placeLine(context, forecast, isCurrent, now))
        showCurrent(
            context,
            look,
            views,
            weather,
            store.warningsFrom(now, shown?.favoriteId),
            store.temperatureUnit,
            now,
        )
        val showsBeside = clockPlace != ClockPlace.TOP_RIGHT && showBeside(context, look, views, store, now)
        views.setVisible(R.id.beside, showsBeside)
        if (showsBeside) views.setVisible(R.id.clock_corner_box, false)
        // Its room goes to the others once it is empty.
        val hasMoreAtTop =
            showsBeside || clockPlace != ClockPlace.OFF || store.showsRefreshButton || store.showsSettingsButton
        views.setVisible(R.id.top, !hidesPlace || hasMoreAtTop)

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
        showArrow(R.id.earlier_days, R.id.earlier_days_room, dayLine.earlier?.let { shownStart.copy(day = it) })
        showArrow(R.id.later_days, R.id.later_days_room, dayLine.later?.let { shownStart.copy(day = it) })
        showArrow(R.id.earlier_hours, R.id.earlier_hours_room, hourLine.earlier?.let { shownStart.copy(hour = it) })
        showArrow(R.id.later_hours, R.id.later_hours_room, hourLine.later?.let { shownStart.copy(hour = it) })

        val hoursWidth = width - SIDES
        showDays(context, look, views, weather.moonAt(now), dayLine.shown, store, hoursWidth * DAYS_SHARE, onDay)
        // Where the chance of rain goes, a sunset has its name. Level on every part of the timeline.
        val hasChanceRow = store.showsChanceOfRain || timeline.any { it is SunEvent }
        showTimeline(context, look, views, weather, hourLine.shown, store, hasChanceRow, hoursWidth)
        return views
    }

    /** What stands in the place of the weather while there is none. */
    private fun messageFor(
        context: Context,
        store: WeatherStore,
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
        context: Context,
        look: WidgetLook,
        views: RemoteViews,
        weather: Weather,
        warnings: List<Warning>,
        unit: TemperatureUnit,
        now: Instant,
    ) {
        look.setIcon(context, views, R.id.icon, weather.condition, weather.currentMoon(now))
        val temperature = context.getString(R.string.degrees, unit.degrees(weather.temperature))
        look.setText(context, views, R.id.temperature, temperature)
        val temperatureWidth = widthOf(temperature, TEMPERATURE_WEIGHT, "sans-serif-light") * WIDTH_MARGIN
        views.setImageViewBitmap(R.id.temperature_width, emptyPicture(temperatureWidth, TEMPERATURE_WIDTH_WEIGHT))
        val highlights =
            if (warnings.isEmpty()) {
                look.paintTexts(context, views, R.color.widget_day, R.color.widget_day_light, R.id.highlights)
                weather.highlights(context, now, unit).take(MAX_HIGHLIGHTS).joinToString(" · ")
            } else {
                look.paintTexts(context, views, R.color.widget_warning, R.color.widget_warning_light, R.id.highlights)
                warningLine(context, warnings, now, weather.zone)
            }
        look.setText(context, views, R.id.highlights, highlights)
        views.setVisible(R.id.highlights_line, highlights.isNotEmpty())
        val isShort = widthOf(highlights, HIGHLIGHTS_WEIGHT) <= ICON_WEIGHT + temperatureWidth
        views.setVisible(R.id.highlights_end, isShort)
        val side = if (isShort) Gravity.CENTER_HORIZONTAL else Gravity.START
        views.setInt(R.id.highlights, "setGravity", side or Gravity.CENTER_VERTICAL)
    }

    /** Fills the top right with the weather at a favorite. False when the person wants none there now, or it isn't known. */
    private fun showBeside(
        context: Context,
        look: WidgetLook,
        views: RemoteViews,
        store: WeatherStore,
        now: Instant,
    ): Boolean {
        val favorite = store.shownBeside ?: return false
        val weather = store.forecastOf(favorite.id)?.takeIf { it.covers(now) }?.weatherAt(now) ?: return false
        val degrees = store.temperatureUnit.degrees(weather.temperature)
        val text = context.getString(R.string.place_temperature, favorite.name, degrees)
        look.setText(context, views, R.id.beside_temperature, text)
        look.setIcon(context, views, R.id.beside_icon, weather.condition, weather.currentMoon(now))
        return true
    }

    /** Fills the line of days, which is [width] wide, with [shown]. */
    private fun showDays(
        context: Context,
        look: WidgetLook,
        views: RemoteViews,
        moon: Moon,
        shown: List<Day>,
        store: WeatherStore,
        width: Float,
        onDay: RemoteViews.(column: Int, day: Day) -> Unit,
    ) {
        val showsChance = store.showsChanceOfRain
        views.setFloat(R.id.days_box, "setWeightSum", if (showsChance) DAYS_WEIGHTS_WITH_CHANCE else DAYS_WEIGHTS)
        views.removeAllViews(R.id.days)
        for (day in shown) {
            // Also before the first, which stands beside the current weather.
            views.addGaps(context, R.id.days, gapsFor(width, shown.size, shown.size))
            val column = drawDay(context, look, day, moon, store.temperatureUnit)
            column.onDay(R.id.column, day)
            if (showsChance) column.showChance(context, look, R.string.percent, day.chanceOfRain)
            views.addView(R.id.days, column)
        }
    }

    private fun showClock(
        context: Context,
        look: WidgetLook,
        views: RemoteViews,
        clock: RemoteViews?,
        place: ClockPlace,
    ) {
        val isInMiddle = place == ClockPlace.MIDDLE
        val isInCorner = place == ClockPlace.TOP_RIGHT
        views.setVisible(R.id.clock_middle_box, isInMiddle)
        views.setVisible(R.id.open_clock_middle, isInMiddle)
        // Beside a clock in the middle, it is an empty room, until a favorite's weather takes that.
        views.setVisible(R.id.clock_corner_box, isInMiddle || isInCorner)
        views.setVisible(R.id.open_clock_corner, isInCorner)
        views.removeAllViews(R.id.clock_middle_box)
        views.removeAllViews(R.id.clock_corner_box)
        if (clock == null || place == ClockPlace.OFF) return
        look.paintTexts(context, clock, R.color.widget_text, R.color.widget_text_light, R.id.clock)
        val side = if (isInMiddle) Gravity.CENTER_HORIZONTAL else Gravity.END
        clock.setInt(R.id.clock, "setGravity", side or Gravity.CENTER_VERTICAL)
        views.addView(if (isInMiddle) R.id.clock_middle_box else R.id.clock_corner_box, clock)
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
        width: Float,
    ) {
        views.removeAllViews(R.id.hours)
        if (shown.isEmpty()) return
        val unit = store.temperatureUnit
        val hasLine = store.showsTemperatureLine && shown.any { it is Hour }
        val isColored = hasLine && store.colorsLineByWeather
        val hasIcons = store.showsHourIcons || !isColored
        val colors = store.lineColors
        val hotFrom = store.hotFrom
        val gaps = if (shown.size == 1) 0 else gapsFor(width, shown.size, shown.size - 1)
        val curve =
            TemperatureCurve(
                shown.map { moment ->
                    (moment as? Hour)?.let {
                        val degrees = unit.degrees(it.temperature)
                        if (isColored) {
                            val condition = weather.shownDuring(it)
                            val color = LineColor.colorOf(colors, condition, it.isDay, degrees, unit, hotFrom)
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
                    val hasRoom = shown.size * COLUMN_WIDTH <= width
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
            Icon.createWithBitmap(curve.draw(context, width, thickness, COLUMN_WEIGHT, gaps, isOnLight))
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

    /** In dp, how wide the widget has to be for all that the person wants on its lines. */
    fun roomyWidth(context: Context): Float {
        val store = WeatherStore(context)
        val days = minOf(store.daysPerLine, store.daysShown) * ROOMY_DAY_WIDTH / DAYS_SHARE
        val hours = minOf(store.hoursPerLine, store.hoursShown) * ROOMY_HOUR_WIDTH
        return SIDES + maxOf(days, hours)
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

    /** One of 0% or unknown keeps its place empty, so that the columns stay level. */
    private fun RemoteViews.showChance(
        context: Context,
        look: WidgetLook,
        format: Int,
        percent: Int?,
    ) {
        look.setText(context, this, R.id.chance, chanceText(context, percent, format))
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
