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
     * Tells of the next rain in the saved forecast if it is due, and sets the alarm for it if it isn't. Every new
     * forecast needs it again, because the rain can have moved.
     */
    fun update(
        context: Context,
        now: Instant = Instant.now(),
    ) {
        val store = WeatherStore(context)
        val forecast = store.forecast?.takeIf { Duration.between(it.fetchedAt, now) < FORECAST_LASTS }
        val spell = forecast?.weather?.nextWetSpell(now) ?: return stop(context)
        val zone = forecast.weather.zone
        val due = maxOf(spell.start - LEAD, spell.start.toLocalDate().atTime(Weather.MORNING, 0)).at(zone)
        if (now < due) {
            // Also on a sleeping phone, at most once for each rain: a heads-up is for one that is in a pocket.
            context
                .getSystemService(AlarmManager::class.java)
                .setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, due.toEpochMilli(), alarm(context))
            return
        }
        // Rain that the forecast moved a little is still the one the person knows of.
        if (spell.start.at(zone) < store.toldOfRainUntil) return
        val end = spell.end.at(zone)
        Notice.RAIN.cancel(context)
        Notice.RAIN.show(
            context,
            title =
                context.getString(
                    R.string.rain_around,
                    context.getString(spell.condition.label),
                    spell.start.hourText(context),
                ),
            text = context.getString(R.string.rain_until, endText(context, spell)),
            lasts = Duration.between(now, end),
        )
        store.toldOfRainUntil = end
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
