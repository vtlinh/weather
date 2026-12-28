package vu.linh.weather

import android.content.Context
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/** Tells the person of official warnings: once of each, and at night only of the worst. */
object WarningAlert {
    /** Tells of those of the next 24 hours that are new. In the morning, that is also what came at night. */
    @Synchronized
    fun update(
        context: Context,
        now: Instant = Instant.now(),
    ) {
        val store = WeatherStore(context)
        val zone = store.forecast?.weather?.zone
        val warnings = store.warningsFrom(now)
        if (zone == null || warnings.isEmpty()) return Notice.WARNINGS.cancel(context)
        val told = store.toldOfWarnings
        val area = store.place?.area

        // Services send the same warning again whenever they reword or extend it, so this is all that tells it apart.
        fun keyOf(warning: Warning) = "$area ${warning.severity} ${warning.event}"
        val (known, others) =
            warnings.partition { warning ->
                told[keyOf(warning)]?.let { warning.start < it } ?: false
            }
        val isAwake = Weather.isAwakeAt(LocalDateTime.ofInstant(now, zone))
        val news = others.filter { isAwake || it.severity == Severity.EXTREME }
        val isShown = news.isNotEmpty() && tell(context, news, now, zone)
        val toldNow = (if (isShown) known + news else known).groupBy(::keyOf)
        store.toldOfWarnings =
            told.filterValues { it > now } + toldNow.mapValues { (_, same) -> same.maxOf(Warning::end) }
    }

    private fun tell(
        context: Context,
        news: List<Warning>,
        now: Instant,
        zone: ZoneId,
    ): Boolean {
        val worst = news.first()
        val more = news.distinctBy(Warning::title).size - 1
        val moreText =
            if (more == 0) null else context.resources.getQuantityString(R.plurals.more_warnings, more, more)
        Notice.WARNINGS.cancel(context)
        return Notice.WARNINGS.show(
            context,
            title = worst.title,
            text = listOfNotNull(worst.timeText(context, now, zone), moreText).joinToString(" · "),
            lasts = Duration.between(now, news.maxOf(Warning::end)),
            onTap = DayActivity.openWarned(context),
        )
    }
}

/** "Until Thu 3 PM", or "Thu 10 AM to Fri 3 AM" for one that hasn't started. */
fun Warning.timeText(
    context: Context,
    now: Instant,
    zone: ZoneId,
): String {
    fun textOf(time: Instant) = LocalDateTime.ofInstant(time, zone).dayAndTimeText(context)
    if (start <= now) return context.getString(R.string.warning_until, textOf(end))
    return context.getString(R.string.warning_from_to, textOf(start), textOf(end))
}
