package vu.linh.weather

import android.content.Context
import android.location.Geocoder
import org.json.JSONException
import java.io.IOException
import java.util.Locale

private const val MOST_FOUND = 6

/** In meters. Closer than this, two answers are the same address written in two ways. */
private const val SAME_ADDRESS = 100f

/**
 * The places for an [address] that can still be incomplete. The phone knows most house numbers, and Photon what the
 * text may become. Blocking; throws [IOException] when neither can be asked.
 */
fun findAddresses(
    context: Context,
    address: String,
    get: (String) -> String = ::httpGet,
): List<City> {
    val fromPhone = addressesFromPhone(context, address)
    val fromWeb =
        try {
            val locale = Locale.getDefault()
            Photon.parsePlaces(get(Photon.searchUrl(address, locale.language)), locale.country)
        } catch (e: IOException) {
            if (fromPhone.isEmpty()) throw e
            emptyList()
        } catch (e: JSONException) {
            if (fromPhone.isEmpty()) throw e
            emptyList()
        }
    val others = fromWeb.filter { city -> fromPhone.none { it.place.isNear(city.place) } }
    return (fromPhone + others).distinctBy(City::fullName).take(MOST_FOUND)
}

private fun addressesFromPhone(
    context: Context,
    address: String,
): List<City> {
    val found =
        try {
            // The replacement needs Android 13, and this already runs in the background.
            @Suppress("DEPRECATION")
            Geocoder(context).getFromLocationName(address, 5).orEmpty()
        } catch (_: IOException) {
            emptyList()
        }
    return found.mapNotNull {
        val name = placeName(listOf(it)) ?: return@mapNotNull null
        City(name.at(it.latitude, it.longitude), fullName = it.getAddressLine(0) ?: name.text)
    }
}

private fun Place.isNear(other: Place): Boolean = metersTo(other) < SAME_ADDRESS

/**
 * The cities that [text] names. When there are none, it is an address for [addressSearch], because Open-Meteo knows no
 * streets. Blocking.
 */
fun findCitiesOrAddresses(
    text: String,
    get: (String) -> String,
    addressSearch: (String) -> List<City>,
): List<City> =
    OpenMeteo
        .parseCities(get(OpenMeteo.citySearchUrl(text, Locale.getDefault().language)))
        .ifEmpty { addressSearch(text) }

/** What [spot] is called, as the phone says or else [BigDataCloud], which may only be asked where the phone is. Blocking. */
fun placeNameAt(
    context: Context,
    spot: Spot,
    get: (String) -> String,
): PlaceName? = nameFromPhone(context, spot.latitude, spot.longitude) ?: nameFromWeb(context, spot, get)

private fun nameFromWeb(
    context: Context,
    spot: Spot,
    get: (String) -> String,
): PlaceName? {
    val language = Locale.getDefault().language
    return try {
        BigDataCloud.parsePlaceName(
            get(BigDataCloud.placeNameUrl(spot.latitude, spot.longitude, language)),
            atSea = context.getString(R.string.at_sea),
        )
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    }
}

/** The city that the phone says is there, as [placeName] writes it. Blocking. */
private fun nameFromPhone(
    context: Context,
    latitude: Double,
    longitude: Double,
): PlaceName? =
    try {
        // The replacement needs Android 13, and this already runs in the background.
        @Suppress("DEPRECATION")
        Geocoder(context).getFromLocation(latitude, longitude, 5)?.let(::placeName)
    } catch (_: IOException) {
        null
    }
