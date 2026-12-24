package vu.linh.weather

import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.UUID

/**
 * The warnings that the weather services of the world publish, each in a feed of its own. A feed lists messages for the
 * whole country, and only the messages say where they are for. So each is fetched once, and kept in [folder] for as long
 * as the feed lists it.
 */
class CapFeeds(
    private val folder: File,
    private val get: (String) -> String,
) {
    /**
     * The warnings at [place] that aren't over, in [language] where there is a choice. Blocking. Empty when its
     * [country], a code of two letters, has no feed. Throws [IOException] when it has but none can be fetched, or when that can't be found out.
     */
    fun warningsAt(
        place: Place,
        country: String,
        language: String,
        now: Instant,
    ): List<Warning> {
        folder.mkdirs()
        val messages = messagesAt(linksIn(feedsOf(country, language, now), since = now - OLDEST).take(MOST_MESSAGES))
        val replaced = messages.flatMap(CapMessage::replaces).toSet()
        return messages
            .filter { it.id !in replaced }
            .flatMap { it.warningsAt(place, language) }
            .filter { it.end > now }
    }

    /** A country can have several feeds, and one that is down for good must not silence the others. */
    private fun linksIn(
        feeds: List<String>,
        since: Instant,
    ): List<String> {
        var failure: IOException? = null
        val links =
            feeds.mapNotNull { feed ->
                try {
                    Cap.linksIn(get(feed), since)
                } catch (e: IOException) {
                    failure = e
                    null
                }
            }
        failure?.let { if (links.isEmpty()) throw it }
        return links.flatten()
    }

    /** Without those that can't be fetched or read, or not in time. The next time asks for them again. */
    private fun messagesAt(links: List<String>): List<CapMessage> {
        val files = links.associateWith { File(folder, "${UUID.nameUUIDFromBytes(it.toByteArray())}.xml") }
        folder.listFiles { file -> file.extension == "xml" && file !in files.values }?.forEach(File::delete)
        val stopAt = System.nanoTime() + LONGEST.toNanos()
        return files.mapNotNull { (link, file) ->
            try {
                when {
                    file.exists() -> {
                        Cap.parseMessage(file.readText())
                    }

                    System.nanoTime() < stopAt -> {
                        get(link).let { xml ->
                            Cap.parseMessage(xml).also { file.replace(xml) }
                        }
                    }

                    else -> {
                        null
                    }
                }
            } catch (_: IOException) {
                null
            }
        }
    }

    /** Where the weather services of [country] publish. One that does so in several languages has a feed for each. */
    private fun feedsOf(
        country: String,
        language: String,
        now: Instant,
    ): List<String> {
        val list = File(folder, "feeds.json")
        val isRecent = Duration.between(Instant.ofEpochMilli(list.lastModified()), now) < FEEDS_LAST
        if (isRecent) return parseFeeds(list.readText(), country, language)
        val json =
            try {
                get(FEEDS_URL)
            } catch (e: IOException) {
                if (!list.exists()) throw e
                return parseFeeds(list.readText(), country, language)
            }
        return parseFeeds(json, country, language).also { list.replace(json) }
    }

    private fun parseFeeds(
        json: String,
        country: String,
        language: String,
    ): List<String> {
        val sources = JSONObject(json).getJSONArray("sources")
        return List(sources.length()) { sources.getJSONObject(it).getJSONObject("source") }
            .filter { it.getString("authorityCountry").equals(country, ignoreCase = true) }
            .filter { it.getBoolean("sourceIsOfficial") && it.getString("capAlertFeed").startsWith("https://") }
            .groupBy { it.getString("authorityAbbrev") }
            .values
            .map { feeds ->
                // Such as "de-dwd-en".
                val inLanguage = feeds.associateBy { it.getString("sourceId").substringAfterLast("-") }
                (inLanguage[language] ?: inLanguage["en"] ?: feeds.first()).getString("capAlertFeed")
            }
    }

    private companion object {
        /** The list of https://alert-hub.org, which gathers the warnings of all countries. */
        const val FEEDS_URL = "https://alert-hub-sources.s3.amazonaws.com/json"
        val FEEDS_LAST: Duration = Duration.ofDays(7)

        /** Hardly any warning is known longer before, and some feeds never drop the old ones. */
        val OLDEST: Duration = Duration.ofDays(7)
        const val MOST_MESSAGES = 1000

        /** How long to fetch messages at once. Android stops the job after ten minutes. */
        val LONGEST: Duration = Duration.ofMinutes(3)
    }
}

/** Under another name until it is whole, so that nothing reads half of it. */
private fun File.replace(text: String) {
    val part = File("$path.part")
    part.writeText(text)
    if (!part.renameTo(this)) throw IOException("Could not keep $name")
}
