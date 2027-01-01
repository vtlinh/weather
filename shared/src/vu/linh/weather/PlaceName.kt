package vu.linh.weather

import android.location.Address
import org.json.JSONObject
import java.util.Locale

/** "New York, NY" in the United States and "London, United Kingdom" elsewhere. Null when a part is unknown. */
fun placeName(
    city: String?,
    region: String?,
    country: String?,
    countryCode: String?,
): String? {
    if (city.isNullOrBlank()) return null
    if (countryCode.equals("US", ignoreCase = true)) {
        return if (region.isNullOrBlank()) null else "$city, ${STATE_CODES[region] ?: region}"
    }
    return if (country.isNullOrBlank()) null else joinName(city, country)
}

/** "London, England, United Kingdom", leaving out parts that are empty or repeat another: "Singapore". */
fun joinName(vararg parts: String?): String =
    parts
        .filterNot { it.isNullOrBlank() }
        .distinct()
        .joinToString(", ")

/** Of a state in the United States or of a country, named in the phone's language or in English. Null when neither knows it. */
fun countryCodeOf(area: String): String? {
    if (area in STATE_CODES.values) return "US"
    return Locale.getISOCountries().find { code ->
        listOf(Locale.getDefault(), Locale.ENGLISH).any { countryNameOf(code, it).equals(area, true) }
    }
}

private fun countryNameOf(
    code: String,
    language: Locale,
): String =
    Locale
        .Builder()
        .setRegion(code)
        .build()
        .getDisplayCountry(language)

/** What [placeName] calls a place, the country it is in, and whether it is a city, not only a region or the sea. */
data class PlaceName(
    val text: String,
    val countryCode: String?,
    val isCity: Boolean = true,
) {
    /** Without the state or country. */
    val city: String get() = text.substringBefore(", ")

    fun at(spot: Spot): Place = Place(text, spot.latitude, spot.longitude, countryCode)
}

/** From the phone's own answers for one position, the most precise first. */
fun placeName(addresses: List<Address>): PlaceName? =
    cityName(addresses) ?: firstName(addresses, Address::getSubAdminArea)

/** As [placeName], but null rather than the county or municipality, which can be named after a town far away. */
fun cityName(addresses: List<Address>): PlaceName? =
    firstName(addresses, Address::getLocality) ?: firstName(addresses, Address::getSubLocality)

/** Region and country come from the same answer as the city: another answer can be across a border. */
private fun firstName(
    addresses: List<Address>,
    cityOf: (Address) -> String?,
): PlaceName? =
    addresses.firstNotNullOfOrNull { address ->
        placeName(cityOf(address), address.adminArea, address.countryName, address.countryCode)
            ?.let { PlaceName(it, address.countryCode) }
    }

/**
 * BigDataCloud's free API, for when the phone can't name a place. It needs no key, but it may only be
 * asked about where the phone is now, and only by the phone itself.
 */
object BigDataCloud {
    fun placeNameUrl(
        spot: Spot,
        language: String,
    ): String =
        "https://api.bigdatacloud.net/data/reverse-geocode-client" +
            // About a kilometer: enough for a city's name.
            "?latitude=%.2f&longitude=%.2f".format(Locale.ROOT, spot.latitude, spot.longitude) +
            "&localityLanguage=$language"

    /**
     * Without a city, the name of the region. Without either, the place is [atSea]. The names it gives a sea are never
     * used: they are terms of law, as "Portugal (Contiguous Zone)", and come instead of a city or a country.
     */
    fun parsePlaceName(
        json: String,
        atSea: String,
    ): PlaceName? {
        val answer = JSONObject(json)
        val city = answer.text("city")
        val region = answer.text("principalSubdivision")
        val countryCode = answer.text("countryCode")
        if (countryCode == null || (city ?: region) == null) return PlaceName(atSea, countryCode, isCity = false)
        return placeName(city ?: region, region, countryNameOf(countryCode, Locale.getDefault()), countryCode)
            ?.let { PlaceName(it, countryCode, isCity = city != null) }
    }
}

/** A state named in another language isn't here, and stays written out. */
val STATE_CODES =
    mapOf(
        "Alabama" to "AL",
        "Alaska" to "AK",
        "Arizona" to "AZ",
        "Arkansas" to "AR",
        "California" to "CA",
        "Colorado" to "CO",
        "Connecticut" to "CT",
        "Delaware" to "DE",
        "District of Columbia" to "DC",
        "Washington, D.C." to "DC",
        "Florida" to "FL",
        "Georgia" to "GA",
        "Hawaii" to "HI",
        "Idaho" to "ID",
        "Illinois" to "IL",
        "Indiana" to "IN",
        "Iowa" to "IA",
        "Kansas" to "KS",
        "Kentucky" to "KY",
        "Louisiana" to "LA",
        "Maine" to "ME",
        "Maryland" to "MD",
        "Massachusetts" to "MA",
        "Michigan" to "MI",
        "Minnesota" to "MN",
        "Mississippi" to "MS",
        "Missouri" to "MO",
        "Montana" to "MT",
        "Nebraska" to "NE",
        "Nevada" to "NV",
        "New Hampshire" to "NH",
        "New Jersey" to "NJ",
        "New Mexico" to "NM",
        "New York" to "NY",
        "North Carolina" to "NC",
        "North Dakota" to "ND",
        "Ohio" to "OH",
        "Oklahoma" to "OK",
        "Oregon" to "OR",
        "Pennsylvania" to "PA",
        "Rhode Island" to "RI",
        "South Carolina" to "SC",
        "South Dakota" to "SD",
        "Tennessee" to "TN",
        "Texas" to "TX",
        "Utah" to "UT",
        "Vermont" to "VT",
        "Virginia" to "VA",
        "Washington" to "WA",
        "West Virginia" to "WV",
        "Wisconsin" to "WI",
        "Wyoming" to "WY",
    )
