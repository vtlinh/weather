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

    /** For the addresses around, the closest first. */
    fun nearbyUrl(
        spot: Spot,
        language: String,
    ): String = reverseUrl(spot, language) + "&radius=5"

    /** What most addresses around a place say. The [district] is a part of the city, or a town of its own in a municipality. */
    class Around(
        val city: PlaceName?,
        val district: PlaceName?,
    )

    fun parseAround(json: String): Around {
        val addresses = featuresIn(json).map { it.getJSONObject("properties") }
        return Around(city = mostCommon("city", addresses), district = mostCommon("district", addresses))
    }

    private fun mostCommon(
        field: String,
        addresses: List<JSONObject>,
    ): PlaceName? =
        addresses
            .mapNotNull { it.placeNamed(it.text(field)) }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key

    /** For the cities, towns and villages called like [name], those around [spot] first. */
    fun townsUrl(
        name: PlaceName,
        spot: Spot,
        language: String,
    ): String = searchUrl(name.city, language) + around(spot) + "&layer=city"

    /** As [townsUrl], for a town or village that lies in a municipality. Parts of a city are left out. */
    fun townsInMunicipalityUrl(
        name: PlaceName,
        spot: Spot,
        language: String,
    ): String =
        searchUrl(name.city, language) + around(spot) + "&layer=district&osm_tag=place:town&osm_tag=place:village"

    private fun around(spot: Spot): String = "&lat=%.1f&lon=%.1f".format(Locale.ROOT, spot.latitude, spot.longitude)

    /** How many meters [spot] is from each of the towns in [json] that are called [name], in the same country. */
    fun metersToTowns(
        json: String,
        name: PlaceName,
        spot: Spot,
    ): List<Float> =
        featuresIn(json)
            .filter { town ->
                val properties = town.getJSONObject("properties")
                // Not the country's name, which the phone can have in another language.
                properties.text("name") == name.city &&
                    (
                        name.countryCode == null ||
                            name.countryCode.equals(properties.text("countrycode"), ignoreCase = true)
                    )
            }.map { positionOf(it).metersTo(spot) }

    /** For the cities, towns and villages within 50 miles, the closest first. */
    fun closestTownUrl(
        spot: Spot,
        language: String,
    ): String = reverseUrl(spot, language) + "&radius=80&layer=city"

    private fun reverseUrl(
        spot: Spot,
        language: String,
    ): String =
        // About a hundred meters, because the next city can begin that close.
        "https://photon.komoot.io/reverse?lat=%.3f&lon=%.3f".format(Locale.ROOT, spot.latitude, spot.longitude) +
            "&limit=$MOST_ANSWERS&lang=${known(language)}"

    private fun known(language: String): String = if (language in LANGUAGES) language else "en"

    /** Null when there is none. */
    fun parseClosestTown(json: String): PlaceName? {
        val towns = featuresIn(json).map { it.getJSONObject("properties") }
        return towns.firstNotNullOfOrNull { town -> town.placeNamed(town.text("name")) }
    }

    private fun featuresIn(json: String): List<JSONObject> = JSONObject(json).getJSONArray("features").objects()

    /** With the name [city], and the rest as these properties say. */
    private fun JSONObject.placeNamed(city: String?): PlaceName? {
        val countryCode = text("countrycode")
        return placeName(city, text("state"), text("country"), countryCode)?.let { PlaceName(it, countryCode) }
    }

    /** The places in [json], those in the country with the code [homeCountry] first. */
    fun parsePlaces(
        json: String,
        homeCountry: String,
    ): List<City> =
        featuresIn(json)
            .sortedByDescending { it.getJSONObject("properties").text("countrycode").equals(homeCountry, true) }
            .mapNotNull(::cityOf)

    private fun cityOf(feature: JSONObject): City? {
        val properties = feature.getJSONObject("properties")
        val name = properties.text("name")
        val city =
            properties.text("city")
                ?: name.takeIf { properties.text("osm_key") == "place" }
                ?: listOf("locality", "district", "county", "state").firstNotNullOfOrNull(properties::text)
        val placeName = properties.placeNamed(city) ?: return null
        val street =
            properties.text("street")?.let { listOfNotNull(properties.text("housenumber"), it).joinToString(" ") }
        return City(
            placeName.at(positionOf(feature)),
            fullName = joinName(name.takeIf { it != city }, street, placeName.text),
        )
    }

    private fun positionOf(feature: JSONObject): Spot {
        val position = feature.getJSONObject("geometry").getJSONArray("coordinates")
        return Spot(latitude = position.getDouble(1), longitude = position.getDouble(0))
    }
}
