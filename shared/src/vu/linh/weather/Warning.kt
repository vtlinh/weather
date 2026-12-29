package vu.linh.weather

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** As the Common Alerting Protocol names them, which every source here follows. The worse, the later. */
enum class Severity {
    MODERATE,
    SEVERE,
    EXTREME,
    ;

    companion object {
        /** Null for what is minor or unknown, which isn't worth a warning here. */
        fun of(name: String?): Severity? = entries.find { it.name.equals(name, ignoreCase = true) }
    }
}

/** An official warning of severe weather for one place. Its texts are those of the weather service. */
data class Warning(
    /** The service's own name for it, which tells it apart from others. The person sees its [title]. */
    val event: String,
    val severity: Severity,
    val start: Instant,
    val end: Instant,
    val text: String,
) {
    /** [event] in English where the app knows it, or as it is in the phone's own language. */
    val title: String get() = WarningNames.inEnglish(event, phoneLanguage = Locale.getDefault().language)

    fun toJson(): JSONObject =
        JSONObject()
            .put("event", event)
            .put("severity", severity.name)
            .put("start", start.toEpochMilli())
            .put("end", end.toEpochMilli())
            .put("text", text)

    companion object {
        /** Then the earliest. A severe one often lies within the area of a milder one like it, which adds nothing. */
        fun worstFirst(warnings: List<Warning>): List<Warning> =
            warnings
                .sortedWith(compareByDescending(Warning::severity).thenBy(Warning::start))
                .distinctBy { Triple(it.event, it.start, it.end) }

        fun listToJson(warnings: List<Warning>): String = JSONArray(warnings.map(Warning::toJson)).toString()

        fun listFromJson(json: String): List<Warning> {
            val array = JSONArray(json)
            return List(array.length()) {
                val warning = array.getJSONObject(it)
                Warning(
                    event = warning.getString("event"),
                    severity = Severity.valueOf(warning.getString("severity")),
                    start = Instant.ofEpochMilli(warning.getLong("start")),
                    end = Instant.ofEpochMilli(warning.getLong("end")),
                    text = warning.getString("text"),
                )
            }
        }

        /** What happens and what to do, as paragraphs. Some services break their lines after a fixed width. */
        fun textOf(vararg parts: String?): String =
            parts
                .filterNot { it.isNullOrBlank() }
                .joinToString("\n\n") { part ->
                    part!!
                        .trim()
                        .replace("\r\n", "\n")
                        .replace(BROKEN_LINE, " ")
                }

        /** Between two lines of the same paragraph, unless the next is an item of a list. */
        private val BROKEN_LINE = Regex("""(?<=\S)[ \t]*\n(?![ \t]*(\n|[-*•.–]))[ \t]*""")
    }
}

/** "Storm until 3 PM". See [timeAndDayText] for when it names the day. */
fun Warning.titleUntilEnd(
    context: Context,
    now: Instant,
    zone: ZoneId,
    saysTomorrow: Boolean = true,
): String = context.getString(R.string.warning_until, title, textOf(end, context, now, zone, saysTomorrow))

/** "From 10 AM tomorrow", or null when it has started. */
fun Warning.startText(
    context: Context,
    now: Instant,
    zone: ZoneId,
    saysTomorrow: Boolean = true,
): String? =
    if (start <= now) {
        null
    } else {
        context.getString(R.string.warning_from, textOf(start, context, now, zone, saysTomorrow))
    }

private fun textOf(
    time: Instant,
    context: Context,
    now: Instant,
    zone: ZoneId,
    saysTomorrow: Boolean,
): String = time.atZone(zone).toLocalDateTime().timeAndDayText(context, now.atZone(zone).toLocalDate(), saysTomorrow)
