package vu.linh.weather

import android.content.Context
import android.net.Uri
import java.io.IOException
import java.net.URL
import java.net.URLDecoder

/** A place that the person shares from Google Maps. It needs no key: the shared link leads to one with the position. */
object GoogleMaps {
    private val LINK = Regex("""https?://\S+""")

    /** The place itself, then what was searched for, then the middle of the map. */
    private val POSITIONS =
        listOf(
            Regex("""!3d(-?\d+\.\d+)!4d(-?\d+\.\d+)"""),
            Regex("""[?&](?:q|query|ll)=(?:loc:)?(-?\d+\.\d+),\s*(-?\d+\.\d+)"""),
            Regex("""/@(-?\d+\.\d+),(-?\d+\.\d+)"""),
        )
    private val ADDRESSES = listOf(Regex("""[?&](?:q|query)=([^&]+)"""), Regex("""/maps/place/([^/@]+)"""))
    private const val MOST_REDIRECTS = 5

    fun searchUrl(text: String): Uri =
        if (text.isEmpty()) {
            Uri.parse("https://www.google.com/maps")
        } else {
            Uri.parse("https://www.google.com/maps/search/?api=1&query=" + Uri.encode(text))
        }

    fun isLink(text: String): Boolean = linkIn(text) != null

    private fun linkIn(text: String): String? = LINK.find(text)?.value?.takeIf(::isGoogle)

    private fun isGoogle(url: String): Boolean {
        val parsed = Uri.parse(url)
        val host = parsed.host.orEmpty().lowercase()
        return parsed.scheme == "https" &&
            (
                host == "goo.gl" ||
                    host.endsWith(
                        ".goo.gl",
                    ) || Regex("""(.+\.)?google(\.[a-z]{2,3}){1,2}""").matches(host)
            )
    }

    /** The place in a text shared from Google Maps, if it can be told. Blocking; throws [IOException] offline. */
    fun findShared(
        context: Context,
        text: String,
        redirectOf: (String) -> String? = ::httpRedirect,
        nameOf: (Double, Double) -> String? = { latitude, longitude -> nameFromPhone(context, latitude, longitude) },
        findAddress: (String) -> List<City> = { findAddress(context, it) },
    ): List<City> {
        val label =
            text
                .replace(LINK, "")
                .lines()
                .map(String::trim)
                .filter(String::isNotEmpty)
                .joinToString(", ")
        var url = linkIn(text)
        var address: String? = null
        repeat(MOST_REDIRECTS) {
            val current = url ?: return@repeat
            val position = positionIn(current)
            if (position != null) {
                val (latitude, longitude) = position
                val name = nameOf(latitude, longitude) ?: return emptyList()
                return listOf(City(Place(name, latitude, longitude), fullName = label.ifEmpty { name }))
            }
            address = addressIn(current) ?: address
            url =
                if (address ==
                    null
                ) {
                    redirectOf(current)?.let { URL(URL(current), it).toString() }?.takeIf(::isGoogle)
                } else {
                    null
                }
        }
        val known = address ?: label
        return if (known.isEmpty()) emptyList() else findAddress(known)
    }

    /** Also inside the page that asks for consent, whose own address holds the map's. */
    private fun decoded(url: String): String =
        try {
            URLDecoder.decode(url, "UTF-8")
        } catch (_: IllegalArgumentException) {
            url
        }

    private fun positionIn(url: String): Pair<Double, Double>? {
        val match = POSITIONS.firstNotNullOfOrNull { it.find(decoded(url)) } ?: return null
        val (latitude, longitude) = match.destructured
        val position = latitude.toDouble() to longitude.toDouble()
        return position.takeIf { it.first in -90.0..90.0 && it.second in -180.0..180.0 }
    }

    private fun addressIn(url: String): String? =
        ADDRESSES.firstNotNullOfOrNull { it.find(url) }?.let { decoded(it.groupValues[1]) }
}
