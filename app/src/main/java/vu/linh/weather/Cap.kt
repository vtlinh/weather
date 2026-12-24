package vu.linh.weather

import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import java.io.IOException
import java.io.StringReader
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.cos
import kotlin.math.hypot

/** A message in the Common Alerting Protocol, in which most weather services publish their warnings. */
class CapMessage(
    val id: String,
    /** The messages that this one updates or cancels, by [id]. */
    val replaces: Set<String>,
    private val infos: List<Info>,
) {
    /** [infos] can say the same in several languages, and different things of different areas. */
    class Info(
        val language: String,
        val warning: Warning,
        val areas: List<Area>,
    )

    fun warningsAt(
        place: Place,
        language: String,
    ): List<Warning> {
        val languages = infos.map(Info::language).distinct()
        val chosen = listOf(language, "en").find { it in languages } ?: languages.firstOrNull()
        return infos
            .filter { it.language == chosen && it.areas.any { area -> area.contains(place) } }
            .map(Info::warning)
    }
}

sealed interface Area {
    fun contains(place: Place): Boolean

    class Polygon(
        /** Latitudes and longitudes. */
        private val corners: List<Pair<Double, Double>>,
    ) : Area {
        /** Whether a line from the place to the north crosses an odd number of sides. */
        override fun contains(place: Place): Boolean =
            corners.indices.count {
                val (latitude, longitude) = corners[it]
                val (nextLatitude, nextLongitude) = corners[(it + 1) % corners.size]
                (longitude > place.longitude) != (nextLongitude > place.longitude) &&
                    place.latitude < latitude +
                    (nextLatitude - latitude) * (place.longitude - longitude) / (nextLongitude - longitude)
            } % 2 == 1
    }

    class Circle(
        private val latitude: Double,
        private val longitude: Double,
        /** In km. */
        private val radius: Double,
    ) : Area {
        override fun contains(place: Place): Boolean {
            val north = place.latitude - latitude
            val east = (place.longitude - longitude) * cos(Math.toRadians(latitude))
            return hypot(north, east) * KM_PER_DEGREE <= radius
        }
    }

    private companion object {
        const val KM_PER_DEGREE = 111.2
    }
}

/** Reads the messages, and the feeds that list them. Throws [IOException] for what isn't XML. */
object Cap {
    /** Some services start their files with it. No parser wants it. */
    private const val BYTE_ORDER_MARK = '\uFEFF'

    /** How long a warning counts that doesn't say when it ends. */
    private val USUAL_LENGTH = Duration.ofDays(1)

    /** Where the messages in an RSS or Atom feed are, without those from before [since]. */
    fun linksIn(
        feed: String,
        since: Instant,
    ): List<String> =
        parse(feed)
            .let { it.all("item") + it.all("entry") }
            .filter { entry ->
                val time = entry.text("pubDate") ?: entry.text("updated") ?: entry.text("published")
                time?.let(::feedTimeOf)?.let { it >= since } ?: true
            }.mapNotNull(::linkIn)
            .distinct()

    private fun linkIn(entry: Element): String? {
        val links = entry.all("link")
        // Atom has the address in an attribute, and can have one for people beside that of the message.
        val link = links.find { "cap" in it.getAttribute("type") } ?: links.firstOrNull() ?: return null
        return link
            .getAttribute("href")
            .ifBlank { link.textContent.trim() }
            // Android refuses the other, and some services still write it.
            .replaceFirst("http://", "https://")
            .takeIf { it.startsWith("https://") }
    }

    /** Null for a test, and what isn't meant to be shown. */
    fun parseMessage(xml: String): CapMessage? {
        val alert = parse(xml)
        val id = alert.text("identifier")
        if (id == null || alert.text("status") != "Actual") return null
        val isCanceled = alert.text("msgType") == "Cancel"
        val sent = alert.text("sent")?.let(::timeOf) ?: return null
        return CapMessage(
            id = id,
            // Each is "sender,identifier,sent".
            replaces =
                alert
                    .text("references")
                    .orEmpty()
                    .split(Regex("\\s+"))
                    .mapNotNull { it.split(",").getOrNull(1) }
                    .toSet(),
            infos = if (isCanceled) emptyList() else alert.all("info").mapNotNull { infoOf(it, sent) },
        )
    }

    private fun infoOf(
        info: Element,
        sent: Instant,
    ): CapMessage.Info? {
        val severity = Severity.of(info.text("severity")) ?: return null
        val isOver = info.all("responseType").any { it.textContent.trim() == "AllClear" }
        if (isOver || info.all("category").none { it.textContent.trim() == "Met" }) return null
        val start = (info.text("onset") ?: info.text("effective"))?.let(::timeOf) ?: sent
        return CapMessage.Info(
            // CAP says that a missing one means English.
            language =
                info
                    .text("language")
                    .orEmpty()
                    .ifEmpty { "en" }
                    .take(2)
                    .lowercase(),
            warning =
                Warning(
                    event = info.text("event")?.replaceFirstChar(Char::titlecase) ?: return null,
                    severity = severity,
                    start = start,
                    end = info.text("expires")?.let(::timeOf) ?: (start + USUAL_LENGTH),
                    text = Warning.textOf(info.text("description"), info.text("instruction")),
                ),
            areas =
                info.all("polygon").mapNotNull { polygonOf(it.textContent) } +
                    info.all("circle").mapNotNull { circleOf(it.textContent) },
        )
    }

    private fun polygonOf(text: String): Area? {
        val corners = text.trim().split(Regex("\\s+")).map { it.pair() ?: return null }
        return Area.Polygon(corners)
    }

    /** Such as "32.9,-115.9 25". */
    private fun circleOf(text: String): Area? {
        val parts = text.trim().split(Regex("\\s+"))
        val (latitude, longitude) = parts.first().pair() ?: return null
        val radius = parts.getOrNull(1)?.toDoubleOrNull() ?: return null
        return Area.Circle(latitude, longitude, radius)
    }

    private fun String.pair(): Pair<Double, Double>? {
        val numbers = split(",").mapNotNull(String::toDoubleOrNull)
        return if (numbers.size == 2) numbers[0] to numbers[1] else null
    }

    private fun timeOf(text: String): Instant? = readTime(text, DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    /** Atom's times are like those of the messages, and those of RSS like "Tue, 22 Dec 2026 03:00:04 +0000". */
    private fun feedTimeOf(text: String): Instant? =
        timeOf(text) ?: readTime(text, DateTimeFormatter.RFC_1123_DATE_TIME)

    private fun readTime(
        text: String,
        format: DateTimeFormatter,
    ): Instant? =
        try {
            OffsetDateTime.parse(text, format).toInstant()
        } catch (_: DateTimeException) {
            null
        }

    private fun parse(xml: String): Element {
        // No message needs one, and it could make the parser fetch or build anything.
        if ("<!DOCTYPE" in xml) throw IOException("Not a message or a feed")
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        return try {
            factory
                .newDocumentBuilder()
                .parse(
                    InputSource(
                        StringReader(
                            xml.trim {
                                it.isWhitespace() ||
                                    it == BYTE_ORDER_MARK
                            },
                        ),
                    ),
                ).documentElement
        } catch (e: SAXException) {
            throw IOException("Not XML", e)
        }
    }

    /** The elements of this name in any namespace. */
    private fun Element.all(name: String): List<Element> {
        val found = getElementsByTagNameNS("*", name)
        return List(found.length) { found.item(it) as Element }
    }

    private fun Element.text(name: String): String? =
        all(name)
            .firstOrNull()
            ?.textContent
            ?.trim()
            ?.ifEmpty { null }
}
