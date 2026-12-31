package vu.linh.weather

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Tells the person of rain, snow or a storm shortly before it starts, while they are awake. */
object RainAlert {
    /** Sent to [WeatherWidget] by the alarm for the next rain. */
    const val DUE = "vu.linh.weather.RAIN_DUE"

    /** The forecast is only as fine as an hour, so that some rain starts well before its hour. */
    private val LEAD = Duration.ofMinutes(90)

    /** A day, which is the longest that the person can choose between two forecasts, and a margin. */
    private val FORECAST_LASTS = Duration.ofHours(26)

    /**
     * Tells of the rain in the saved forecast that is due, and sets the alarm for the next one. Every new forecast needs
     * it again, because the rain can have moved.
     */
    @Synchronized
    fun update(
        context: Context,
        now: Instant = Instant.now(),
    ) {
        val store = WeatherStore(context)
        val forecast = store.forecast
        // Of another place.
        if (forecast == null) Notice.RAIN.cancel(context)
        val isTooOld = forecast == null || Duration.between(forecast.fetchedAt, now) >= FORECAST_LASTS
        if (isTooOld) return stop(context)
        val zone = forecast.weather.zone
        val (due, later) = forecast.weather.wetSpellsAfter(now).partition { dueTime(it, zone) <= now }
        due.firstOrNull()?.let { tell(context, store, it, zone, now) }
        val next = later.firstOrNull() ?: return stop(context)
        // It wakes the phone, which is likely in a pocket. That is rare enough: once for each rain.
        context
            .getSystemService(AlarmManager::class.java)
            .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, dueTime(next, zone).toEpochMilli(), alarm(context))
    }

    private fun dueTime(
        spell: WetSpell,
        zone: ZoneId,
    ): Instant = maxOf(spell.start - LEAD, spell.start.toLocalDate().atTime(Weather.MORNING, 0)).at(zone)

    private fun tell(
        context: Context,
        store: WeatherStore,
        spell: WetSpell,
        zone: ZoneId,
        now: Instant,
    ) {
        // Rain that the forecast moved a little is still the one the person knows of.
        if (spell.start.at(zone) <= store.toldOfRainUntil) return
        val end = spell.end.at(zone)
        val condition = context.getString(spell.condition.label)
        Notice.RAIN.cancel(context)
        val isShown =
            Notice.RAIN.show(
                context,
                title = context.getString(R.string.rain_around, condition, spell.start.hourText(context)),
                text = context.getString(R.string.rain_until, endText(context, spell)),
                lasts = Duration.between(now, end),
            )
        if (isShown) store.toldOfRainUntil = end
    }

    fun stop(context: Context) = context.getSystemService(AlarmManager::class.java).cancel(alarm(context))

    private fun endText(
        context: Context,
        spell: WetSpell,
    ): String {
        val time = spell.end.hourText(context)
        val date = spell.end.toLocalDate()
        return if (date == spell.start.toLocalDate()) time else "${date.weekdayText()} $time"
    }

    private fun LocalDateTime.at(zone: ZoneId): Instant = atZone(zone).toInstant()

    private fun alarm(context: Context): PendingIntent {
        val intent = Intent(context, WeatherWidget::class.java).setAction(DUE)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }
}
