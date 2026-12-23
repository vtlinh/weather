package vu.linh.weather

import android.net.Uri
import org.json.JSONObject

/**
 * Komoot's search of OpenStreetMap, made for text that is still being typed. It needs no key, and its server is for
 * projects with only occasional searches.
 */
object Photon {
    private const val MOST_ANSWERS = 10

    /** Those it can answer in. It refuses others. */
    private val LANGUAGES = setOf("en", "de", "fr")

    fun searchUrl(
        text: String,
        language: String,
    ): String =
        "https://photon.komoot.io/api?q=${Uri.encode(text)}&limit=$MOST_ANSWERS" +
            "&lang=${if (language in LANGUAGES) language else "en"}"

    /** The places in [json], those in the country with the code [homeCountry] first. */
    fun parsePlaces(
        json: String,
        homeCountry: String,
    ): List<City> {
        val features = JSONObject(json).getJSONArray("features")
        return List(features.length(), features::getJSONObject)
            .sortedByDescending { it.getJSONObject("properties").optString("countrycode").equals(homeCountry, true) }
            .mapNotNull(::cityOf)
    }

    private fun cityOf(feature: JSONObject): City? {
        val properties = feature.getJSONObject("properties")

        fun text(key: String): String? = properties.optString(key).ifBlank { null }
        val name = text("name")
        val city =
            text("city")
                ?: name.takeIf { text("osm_key") == "place" }
                ?: text("locality")
                ?: text("district")
                ?: text("county")
                ?: text("state")
        val placeName = placeName(city, text("state"), text("country"), text("countrycode")) ?: return null
        val street = text("street")?.let { listOfNotNull(text("housenumber"), it).joinToString(" ") }
        val position = feature.getJSONObject("geometry").getJSONArray("coordinates")
        return City(
            Place(placeName, latitude = position.getDouble(1), longitude = position.getDouble(0)),
            fullName = joinName(name.takeIf { it != city }, street, placeName),
        )
    }
}
