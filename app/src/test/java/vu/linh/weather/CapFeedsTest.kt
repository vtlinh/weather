package vu.linh.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.Duration
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
class CapFeedsTest {
    @get:Rule val cache = TemporaryFolder()

    /** In the area of warning.xml. */
    private val inside = Place("Filadelfia, Paraguay", -22.35, -60.03)
    private val now: Instant = Instant.parse("2026-12-24T12:00:00Z")
    private val message = sample("warning.xml")

    private val answers = mutableMapOf<String, String>()
    private val asked = mutableListOf<String>()

    private fun warnings(
        place: Place = inside,
        country: String = "PY",
        language: String = "en",
        at: Instant = now,
    ): List<Warning> {
        asked.clear()
        val feeds =
            CapFeeds(cache.root) { url ->
                asked += url
                answers[url] ?: throw IOException("$url is down")
            }
        return feeds.warningsAt(place, country, language, at)
    }

    private fun publish(vararg messages: String) {
        answers[LIST] = SOURCES
        val items =
            messages.mapIndexed { index, message ->
                val link = "https://example.com/$index-${message.hashCode()}.xml"
                answers[link] = message
                "<item><title>Warning</title><link>$link</link><pubDate>Tue, 22 Dec 2026 03:03:49 +0000</pubDate></item>"
            }
        answers["https://example.com/rss.xml"] =
            """<?xml version="1.0"?><rss version="2.0" xmlns:atom="http://www.w3.org/2005/Atom"><channel>
            <atom:link rel="self" href="https://example.com/rss.xml"/><link>https://example.com</link>
            ${items.joinToString("")}</channel></rss>"""
    }

    @Test
    fun `reads the warnings of the country that are for the place`() {
        publish(message)
        val warning = warnings().single()
        assertEquals("Temperaturas máximas elevadas", warning.event)
        assertEquals(Severity.EXTREME, warning.severity)
        assertEquals(Instant.parse("2026-12-25T07:00:00Z"), warning.start)
        assertEquals(Instant.parse("2026-12-26T06:00:00Z"), warning.end)
        assertEquals(
            "• Temperaturas maximas: entre a 41 a 43 °C.\n\n- Seguir las instrucciones de la SEN y MSPyBS.",
            warning.text,
        )
        assertEquals("another city", emptyList<Warning>(), warnings(Place("Asunción, Paraguay", -25.28, -57.63)))
        assertEquals("over", emptyList<Warning>(), warnings(at = warning.end))
        assertEquals("no feed", emptyList<Warning>(), warnings(country = "LU"))
    }

    @Test
    fun `fetches a message only once, and forgets it with the feed`() {
        publish(message)
        warnings()
        assertEquals(3, asked.size)
        assertEquals(1, warnings().size)
        assertEquals(listOf("https://example.com/rss.xml"), asked)

        publish()
        assertEquals(emptyList<Warning>(), warnings())
        assertEquals(listOf("feeds.json"), cache.root.list()?.toList())
    }

    @Test
    fun `asks again for a message that didn't come, or not as one`() {
        publish(message)
        val link = answers.keys.last { it.endsWith(".xml") && "rss" !in it }
        answers.remove(link)
        assertEquals(emptyList<Warning>(), warnings())
        answers[link] = "<!DOCTYPE html><html><body>Sign in to this Wi-Fi</body></html>"
        assertEquals(emptyList<Warning>(), warnings())
        answers[link] = message
        assertEquals(1, warnings().size)
    }

    @Test
    fun `says when the feed can't be asked`() {
        assertThrows(IOException::class.java) { warnings() }
        answers[LIST] = SOURCES
        assertThrows(IOException::class.java) { warnings() }
    }

    @Test
    fun `goes on when only one of a country's feeds is down`() {
        publish(message)
        answers[LIST] =
            SOURCES.replace("http://example.com/insecure.xml", "https://example.com/gone.xml")
        assertEquals(1, warnings().size)
        assertTrue("https://example.com/gone.xml" in asked)
    }

    @Test
    fun `reads files that start with a byte order mark`() {
        publish("\uFEFF$message")
        answers["https://example.com/rss.xml"] = "\uFEFF" + answers["https://example.com/rss.xml"]
        assertEquals(1, warnings().size)
    }

    @Test
    fun `goes on with an old list of feeds when there is no new one`() {
        publish(message)
        warnings()
        answers.remove(LIST)
        cache.root.resolve("feeds.json").setLastModified((now - Duration.ofDays(8)).toEpochMilli())
        assertEquals(1, warnings().size)
        assertTrue(LIST in asked)
    }

    @Test
    fun `leaves out what was replaced, canceled or isn't a warning of the weather`() {
        val update =
            message
                .replace("3.3.49<", "4<")
                .replace("<cap:msgType>Alert", "<cap:msgType>Update")
                .replace(
                    "<cap:info>",
                    "<cap:references>a@example.com,urn:oid:2.49.0.1.600.0.2026.12.22.3.3.49,2026-12-22T00:03:49-03:00" +
                        "</cap:references><cap:info>",
                ).replace("Extreme", "Severe")
        publish(message, update)
        assertEquals(listOf(Severity.SEVERE), warnings().map(Warning::severity))
        publish(message, update.replace(">Update<", ">Cancel<"))
        assertEquals(emptyList<Warning>(), warnings())

        val others =
            listOf(
                message.replace("Actual", "Test"),
                message.replace(">Met<", ">Geo<"),
                message.replace("Extreme", "Minor"),
                message.replace("Prepare", "AllClear"),
            )
        for (other in others) {
            publish(other)
            assertEquals(other, emptyList<Warning>(), warnings())
        }
    }

    @Test
    fun `takes the phone's language, else English, else what there is`() {
        val info = message.substringAfter("<cap:info>").substringBefore("</cap:info>")
        val english = info.replace(">es<", ">en-US<").replace("Temperaturas máximas elevadas", "Heat")
        publish(message.replace("</cap:info>", "</cap:info><cap:info>$english</cap:info>"))
        assertEquals(listOf("Heat"), warnings(language = "en").map(Warning::event))
        assertEquals(listOf("Heat"), warnings(language = "vi").map(Warning::event))
        assertEquals(listOf("Temperaturas máximas elevadas"), warnings(language = "es").map(Warning::event))
    }

    @Test
    fun `knows circles, and shapes with a dent`() {
        val circle =
            message.replace(Regex("<cap:polygon>.*</cap:polygon>"), "<cap:circle>-22.0,-60.0 50</cap:circle>")
        publish(circle)
        assertEquals("39 km away", 1, warnings().size)
        assertEquals("61 km away", 0, warnings(Place("A, Paraguay", -22.55, -60.03)).size)

        val shape = "0,0 0,10 10,10 10,6 4,6 4,4 10,4 10,0 0,0"
        publish(message.replace(Regex("(?<=<cap:polygon>).*(?=</cap:polygon>)"), shape))
        assertEquals("beside the dent", 1, warnings(Place("A, Paraguay", 8.0, 2.0)).size)
        assertEquals("in the dent", 0, warnings(Place("A, Paraguay", 8.0, 5.0)).size)
        assertEquals("below it", 1, warnings(Place("A, Paraguay", 2.0, 5.0)).size)
    }

    @Test
    fun `finds the messages in an Atom feed, without the old ones`() {
        val feed =
            """<feed xmlns="http://www.w3.org/2005/Atom"><link href="https://example.com/self"/>
            <entry><updated>2026-12-24T10:00:00Z</updated><link href="https://example.com/page"/>
            <link type="application/cap+xml" href="https://example.com/1"/></entry>
            <entry><updated>2026-12-01T10:00:00Z</updated><link href="https://example.com/2"/></entry>
            <entry><link href="http://example.com/3"/></entry></feed>"""
        val links = Cap.linksIn(feed, since = now - Duration.ofDays(7))
        assertEquals(listOf("https://example.com/1", "https://example.com/3"), links)
    }

    private companion object {
        const val LIST = "https://alert-hub-sources.s3.amazonaws.com/json"

        /** Shaped like the real list. */
        val SOURCES =
            """{"sources": [
            ${source("py-dmh-es", "py", "https://example.com/rss.xml")},
            ${source("py-other-es", "py", "http://example.com/insecure.xml")},
            ${source("pa-imhpa-es", "pa", "https://example.com/panama.xml")}
            ]}"""

        fun source(
            id: String,
            country: String,
            feed: String,
        ) = """{"source": {"sourceId": "$id", "sourceIsOfficial": true, "authorityCountry": "$country",
            "authorityAbbrev": "${id.split("-")[1]}", "capAlertFeed": "$feed"}}"""
    }
}
