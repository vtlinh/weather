package vu.linh.weather

import android.net.Uri
import org.json.JSONObject
import java.util.Locale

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
    ): String = "https://photon.komoot.io/api?q=${Uri.encode(text)}&limit=$MOST_ANSWERS&lang=${known(language)}"

    /** For the cities, towns and villages within 50 miles, the closest first. */
    fun closestTownUrl(
        spot: Spot,
        language: String,
    ): String =
        // About a kilometer: enough for the closest town.
        "https://photon.komoot.io/reverse?lat=%.2f&lon=%.2f".format(Locale.ROOT, spot.latitude, spot.longitude) +
            "&radius=80&layer=city&limit=$MOST_ANSWERS&lang=${known(language)}"

    private fun known(language: String): String = if (language in LANGUAGES) language else "en"

    /** Null when there is none. */
    fun parseClosestTown(json: String): PlaceName? {
        val features = JSONObject(json).getJSONArray("features")
        return (0 until features.length()).firstNotNullOfOrNull {
            val town = features.getJSONObject(it).getJSONObject("properties")
            val countryCode = town.text("countrycode")
            placeName(town.text("name"), town.text("state"), town.text("country"), countryCode)
                ?.let { name -> PlaceName(name, countryCode) }
        }
    }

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
