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

/** From the phone's own answers for one position, the most precise first. */
fun placeName(addresses: List<Address>): String? {
    // Region and country come from the same answer as the city: another answer can be across a border.
    for (cityOf in listOf(Address::getLocality, Address::getSubLocality, Address::getSubAdminArea)) {
        val address = addresses.firstOrNull { !cityOf(it).isNullOrBlank() } ?: continue
        return placeName(cityOf(address), address.adminArea, address.countryName, address.countryCode)
    }
    return null
}

/**
 * BigDataCloud's free API, for when the phone can't name a place. It needs no key, but it may only be
 * asked about where the phone is now, and only by the phone itself.
 */
object BigDataCloud {
    fun placeNameUrl(
        latitude: Double,
        longitude: Double,
        language: String,
    ): String =
        "https://api.bigdatacloud.net/data/reverse-geocode-client" +
            // About a kilometre, as for the forecast.
            "?latitude=%.2f&longitude=%.2f".format(Locale.ROOT, latitude, longitude) +
            "&localityLanguage=$language"

    fun parsePlaceName(json: String): String? {
        val answer = JSONObject(json)

        // Not optString: it reads a JSON null as the word "null".
        fun text(key: String): String? = if (answer.isNull(key)) null else answer.getString(key).ifBlank { null }
        return placeName(
            text("city") ?: text("locality"),
            text("principalSubdivision"),
            text("countryName"),
            text("countryCode"),
        )
    }
}

/** A state named in another language isn't here, and stays written out. */
private val STATE_CODES =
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
