package vu.linh.weather

import android.content.Context
import android.location.Address
import android.location.Geocoder
import org.json.JSONException
import java.io.IOException
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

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

/** What [spot] is called: its city or the closest town, or without one the region or that it is at sea. Only for where the phone is. Blocking. */
fun placeNameAt(
    context: Context,
    spot: Spot,
    get: (String) -> String,
): PlaceName? =
    nameFromPhone(context, spot.latitude, spot.longitude)
        ?: closestTown(spot.latitude, spot.longitude) { north, east -> addressesAt(context, north, east) }
        ?: nameFromWeb(context, spot, get)

private fun nameFromWeb(
    context: Context,
    spot: Spot,
    get: (String) -> String,
): PlaceName? {
    val language = Locale.getDefault().language
    val answer = orNull { get(BigDataCloud.placeNameUrl(spot.latitude, spot.longitude, language)) }
    val name = answer?.let { orNull { BigDataCloud.parsePlaceName(it, atSea = context.getString(R.string.at_sea)) } }
    if (name?.isCity == true) return name
    return orNull { Photon.parseClosestTown(get(Photon.closestTownUrl(spot, language))) } ?: name
}

/** Null when [ask] can't get its answer or read it. */
fun <T> orNull(ask: () -> T?): T? =
    try {
        ask()
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    }

/** The city that the phone says is there, as [placeName] writes it. Blocking. */
private fun nameFromPhone(
    context: Context,
    latitude: Double,
    longitude: Double,
): PlaceName? = placeName(addressesAt(context, latitude, longitude).orEmpty())

/**
 * The closest town to a position that has none itself, as off a coast. The phone only names a position, so [addressesAt]
 * is asked for some around it, farther and farther away. A few answers can fail, as with the weak internet of a ship.
 * Null when there is no town within 50 miles, or when all of them fail. Blocking.
 */
fun closestTown(
    latitude: Double,
    longitude: Double,
    addressesAt: (Double, Double) -> List<Address>?,
): PlaceName? {
    for (kilometers in listOf(10, 25, 50, 80)) {
        val answers =
            (0 until 360 step 45).mapNotNull { direction ->
                val angle = Math.toRadians(direction.toDouble())
                val north = kilometers * cos(angle) / KILOMETERS_PER_DEGREE
                val east = kilometers * sin(angle) / KILOMETERS_PER_DEGREE / cos(Math.toRadians(latitude))
                addressesAt(latitude + north, longitude + east)
            }
        if (answers.isEmpty()) return null
        answers
            .flatten()
            .filter { it.hasLatitude() && it.hasLongitude() }
            .map { it to metersBetween(latitude, longitude, it.latitude, it.longitude) }
            // Its center can be farther away than the position that led to it.
            .filter { (_, distance) -> distance <= FIFTY_MILES }
            .sortedBy { (_, distance) -> distance }
            .firstNotNullOfOrNull { (address, _) -> placeName(listOf(address)) }
            ?.let { return it }
    }
    return null
}

private const val KILOMETERS_PER_DEGREE = 111.2

/** In meters. */
private const val FIFTY_MILES = 80_467f

/** Null when the phone can't say, as without internet. */
private fun addressesAt(
    context: Context,
    latitude: Double,
    longitude: Double,
): List<Address>? =
    try {
        // The replacement needs Android 13, and this already runs in the background.
        @Suppress("DEPRECATION")
        Geocoder(context).getFromLocation(latitude, longitude, 5).orEmpty()
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        // Beyond a pole or the date line.
        emptyList()
    }
