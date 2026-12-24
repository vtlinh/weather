package vu.linh.weather

import android.net.Uri
import org.json.JSONObject

/**
 * Komoot's search of OpenStreetMap, made for text that is still being typed. It needs no key, and its server is for
 * projects with only occasional searches.
 */
object Photon {
    private const val MOST_ANSWERS = 10

    /** Those its server is set up for, besides the local names. */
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
        val name = properties.text("name")
        val city =
            properties.text("city")
                ?: name.takeIf { properties.text("osm_key") == "place" }
                ?: properties.text("locality")
                ?: properties.text("district")
                ?: properties.text("county")
                ?: properties.text("state")
        val countryCode = properties.text("countrycode")
        val placeName =
            placeName(city, properties.text("state"), properties.text("country"), countryCode)
                ?: return null
        val street =
            properties
                .text(
                    "street",
                )?.let { listOfNotNull(properties.text("housenumber"), it).joinToString(" ") }
        val position = feature.getJSONObject("geometry").getJSONArray("coordinates")
        return City(
            Place(placeName, latitude = position.getDouble(1), longitude = position.getDouble(0), countryCode),
            fullName = joinName(name.takeIf { it != city }, street, placeName),
        )
    }
}
