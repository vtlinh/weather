package vu.linh.weather

import android.location.Address
import org.json.JSONObject
import java.util.Locale

/** "City, State" in the United States and "City, Country" elsewhere. Null when a part is unknown. */
fun placeName(
    city: String?,
    region: String?,
    country: String?,
    countryCode: String?,
): String? {
    if (city.isNullOrBlank()) return null
    if (countryCode.equals("US", ignoreCase = true)) {
        return if (region.isNullOrBlank()) null else "$city, $region"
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
    val city =
        addresses.firstNotNullOfOrNull(Address::getLocality)
            ?: addresses.firstNotNullOfOrNull(Address::getSubLocality)
            ?: addresses.firstNotNullOfOrNull(Address::getSubAdminArea)
    return placeName(
        city,
        addresses.firstNotNullOfOrNull(Address::getAdminArea),
        addresses.firstNotNullOfOrNull(Address::getCountryName),
        addresses.firstNotNullOfOrNull(Address::getCountryCode),
    )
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
