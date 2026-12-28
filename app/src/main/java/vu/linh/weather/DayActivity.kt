package vu.linh.weather

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** A day's hours and its sun, in a window over the home screen. It opens with a tap on that day in the widget. */
class DayActivity : Activity() {
    /** Tests replace it. */
    internal var clock: () -> Instant = Instant::now

    /** Dark or light as the widget is, whatever the phone's theme. */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        val isLight = WeatherStore(base).look.isLight(base)
        val night = if (isLight) Configuration.UI_MODE_NIGHT_NO else Configuration.UI_MODE_NIGHT_YES
        applyOverrideConfiguration(Configuration().apply { uiMode = night })
    }

    private val look by lazy { WeatherStore(this).look }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val now = clock()
        val store = WeatherStore(this)
        // The widget may show another place than the one that notifications are about.
        val favoriteId = if (intent.action == WARNED) null else store.shown?.favoriteId
        val forecast = if (intent.action == WARNED) store.forecast else store.shownForecast
        val days = forecast?.weather?.daysFrom(now, Int.MAX_VALUE).orEmpty()
        // The widget can still show a day that has ended since it was drawn.
        val day = days.find { it.key == intent.data?.schemeSpecificPart } ?: days.firstOrNull()
        if (forecast == null || day == null) {
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        setContentView(R.layout.activity_day)
        window.setBackgroundDrawable(look.windowBackground(this, day))
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setText(R.id.place, forecast.placeName)
        val weather = forecast.weather
        showDay(day, weather.moonAt(now), store.temperatureUnit)
        val zone = weather.zone
        // Today, or the night when that comes first.
        val isNow = day == days.first()
        val start =
            if (isNow) {
                now
            } else {
                day.date
                    .atTime(Weather.MORNING, 0)
                    .atZone(zone)
                    .toInstant()
            }
        for (warning in store.warningsFrom(start, favoriteId)) addWarning(warning, now, zone)
        val hours =
            if (isNow) {
                listOfNotNull(weather.hourAt(now)) + weather.hoursFrom(now, NEXT_HOURS)
            } else {
                weather.wakingHoursOf(day.date)
            }
        showHours(hours, weather, store.temperatureUnit)
    }

    private fun showDay(
        day: Day,
        moon: Moon,
        unit: TemperatureUnit,
    ) {
        title =
            if (day.isNight) {
                getText(R.string.tonight)
            } else {
                val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEMMMMd")
                DateTimeFormatter.ofPattern(pattern).format(day.date)
            }
        setText(R.id.title, title)
        showIcon(findViewById(R.id.icon), day.condition, moon.takeIf { day.isNight })
        val condition = getString(day.condition.label)
        setText(R.id.summary, getString(R.string.day_summary, condition, unit.degrees(day.high), unit.degrees(day.low)))
        val sun =
            listOfNotNull(
                day.sunrise?.let { getString(R.string.sunrise, it.minuteText(this)) },
                day.sunset?.let { getString(R.string.sunset, it.minuteText(this)) },
            )
        // Each stays whole where they don't fit on one line.
        setText(R.id.sun, sun.joinToString(" · ") { it.replace(' ', NO_BREAK_SPACE) })
        findViewById<View>(R.id.sun).visibility = if (sun.isEmpty()) View.GONE else View.VISIBLE
    }

    /** Its text can be long, and opens with a tap. */
    private fun addWarning(
        warning: Warning,
        now: Instant,
        zone: ZoneId,
    ) {
        val list = findViewById<ViewGroup>(R.id.warnings)
        val view = layoutInflater.inflate(R.layout.day_warning, list, false)
        view.findViewById<TextView>(R.id.event).text =
            getString(R.string.warning_line, warning.titleUntilEnd(this, now, zone))
        val start = view.findViewById<TextView>(R.id.start)
        start.text = warning.startText(this, now, zone)
        start.visibility = if (start.text.isEmpty()) View.GONE else View.VISIBLE
        val text = view.findViewById<TextView>(R.id.text)
        text.text = warning.text
        text.visibility = if (warning.text.isEmpty()) View.GONE else View.VISIBLE
        view.setOnClickListener { text.maxLines = if (text.maxLines == Int.MAX_VALUE) FEW_LINES else Int.MAX_VALUE }
        text.maxLines = FEW_LINES
        list.addView(view)
    }

    private fun showHours(
        hours: List<Hour>,
        weather: Weather,
        unit: TemperatureUnit,
    ) {
        if (hours.isEmpty()) return
        addRow(
            chance = getString(R.string.rain),
            gusts = getString(R.string.gusts_column),
            uv = getString(R.string.uv_column),
        )
        for (hour in hours) {
            val row =
                addRow(
                    time = hour.time.hourText(this),
                    temperature = getString(R.string.degrees, unit.degrees(hour.temperature)),
                    chance = hour.chanceOfRain?.let { getString(R.string.percent, it) },
                    gusts = hour.gusts?.let { unit.speedText(this, it) },
                    uv = hour.uvIndex?.roundToInt()?.toString(),
                )
            showIcon(row.findViewById(R.id.icon), weather.shownDuring(hour), weather.moonDuring(hour))
        }
    }

    private fun addRow(
        time: String? = null,
        temperature: String? = null,
        chance: String?,
        gusts: String?,
        uv: String?,
    ): View {
        val list = findViewById<ViewGroup>(R.id.hours)
        val row = layoutInflater.inflate(R.layout.day_hour, list, false)
        val texts =
            mapOf(
                R.id.time to time,
                R.id.temperature to temperature,
                R.id.chance to chance,
                R.id.gusts to gusts,
                R.id.uv to uv,
            )
        for ((id, text) in texts) row.findViewById<TextView>(id).text = text
        list.addView(row)
        return row
    }

    private fun showIcon(
        frame: ViewGroup,
        condition: Condition,
        moon: Moon?,
    ) = look.showIcon(frame, condition, moon, isOnLight = !resources.configuration.isNightModeActive)

    private fun setText(
        id: Int,
        text: CharSequence,
    ) {
        findViewById<TextView>(id).text = text
    }

    companion object {
        private const val NO_BREAK_SPACE = '\u00A0'

        /** That today shows after the current one, also past midnight. */
        private const val NEXT_HOURS = 10

        /** Of a warning's text, until a tap opens it. */
        private const val FEW_LINES = 3

        /** Asks for the place that notifications are about. */
        private const val WARNED = "vu.linh.weather.WARNED"

        /** Tells the days apart that the widget can show at the same time. */
        private val Day.key: String
            get() = if (isNight) "night" else date.toString()

        /** Opens the first day of the place that notifications are about, with every warning of the next 24 hours. */
        fun openWarned(context: Context): PendingIntent =
            open(context, Intent(context, DayActivity::class.java).setAction(WARNED))

        /** What a tap on [day] does. */
        fun open(
            context: Context,
            day: Day,
        ): PendingIntent =
            open(context, Intent(context, DayActivity::class.java).setData(Uri.fromParts("day", day.key, null)))

        private fun open(
            context: Context,
            intent: Intent,
        ): PendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }
}
