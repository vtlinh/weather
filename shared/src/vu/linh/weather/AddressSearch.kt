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

    fun askWeb(): List<City> {
        val locale = Locale.getDefault()
        return Photon.parsePlaces(get(Photon.searchUrl(address, locale.language)), locale.country)
    }
    val fromWeb = if (fromPhone.isEmpty()) askWeb() else orNull(::askWeb).orEmpty()
    val others = fromWeb.filter { city -> fromPhone.none { it.place.metersTo(city.place) < SAME_ADDRESS } }
    return (fromPhone + others).distinctBy(City::fullName).take(MOST_FOUND)
}

private fun addressesFromPhone(
    context: Context,
    address: String,
): List<City> {
    val found =
        orNull {
            // The replacement needs Android 13, and this already runs in the background.
            @Suppress("DEPRECATION")
            Geocoder(context).getFromLocationName(address, 5)
        }.orEmpty()
    return found.mapNotNull {
        val name = placeName(listOf(it)) ?: return@mapNotNull null
        City(name.at(Spot(it.latitude, it.longitude)), fullName = it.getAddressLine(0) ?: name.text)
    }
}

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

/**
 * What [spot] is called: its city or the closest town, or without one the region or that it is at sea. Only for where the
 * phone is. Blocking.
 *
 * Towns around it come late, because they would take the place of the city that the phone is in. The city can also be only
 * the municipality, whose own town is far away. Then it is the town that Photon knows there as a part of it.
 */
fun placeNameAt(
    context: Context,
    spot: Spot,
    get: (String) -> String,
    addressesAt: (Spot) -> List<Address>? = { addressesAt(context, it) },
): PlaceName? {
    // Twice, because weak internet can lose an answer.
    val here = addressesAt(spot) ?: addressesAt(spot)
    val language = Locale.getDefault().language
    val around by lazy { askTwice { Photon.parseAround(get(Photon.nearbyUrl(spot, language))) } }
    val city = cityName(here.orEmpty()) ?: around?.city
    if (city != null) {
        val isElsewhere = askTwice { Photon.isTownElsewhere(get(Photon.townsUrl(city, spot, language)), city, spot) }
        return if (isElsewhere == true) around?.district ?: city else city
    }
    placeName(here.orEmpty())?.let { return it }
    val fromWeb by lazy { nameFromWeb(context, spot, get) }
    if (here == null) fromWeb?.takeIf(PlaceName::isCity)?.let { return it }
    return closestTown(spot, addressesAt) ?: fromWeb
}

private fun <T> askTwice(ask: () -> T?): T? = orNull(ask) ?: orNull(ask)

private fun nameFromWeb(
    context: Context,
    spot: Spot,
    get: (String) -> String,
): PlaceName? {
    val language = Locale.getDefault().language
    val answer = orNull { get(BigDataCloud.placeNameUrl(spot, language)) }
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

/**
 * The closest town to a [spot] that has none itself, as off a coast. The phone only names a position, so [addressesAt]
 * is asked for some around it, farther and farther away. A few answers can fail, as with the weak internet of a ship.
 * Null when there is no town within 50 miles, or when all of them fail. Blocking.
 */
fun closestTown(
    spot: Spot,
    addressesAt: (Spot) -> List<Address>?,
): PlaceName? {
    for (kilometers in listOf(10, 25, 50, 80)) {
        val answers =
            (0 until 360 step 45).mapNotNull { direction ->
                val angle = Math.toRadians(direction.toDouble())
                val north = kilometers * cos(angle) / KILOMETERS_PER_DEGREE
                val east = kilometers * sin(angle) / KILOMETERS_PER_DEGREE / cos(Math.toRadians(spot.latitude))
                addressesAt(Spot(spot.latitude + north, spot.longitude + east))
            }
        if (answers.isEmpty()) return null
        answers
            .flatten()
            .filter { it.hasLatitude() && it.hasLongitude() }
            .map { it to spot.metersTo(Spot(it.latitude, it.longitude)) }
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
    spot: Spot,
): List<Address>? =
    try {
        // The replacement needs Android 13, and this already runs in the background.
        @Suppress("DEPRECATION")
        Geocoder(context).getFromLocation(spot.latitude, spot.longitude, 5).orEmpty()
    } catch (_: IOException) {
        null
    } catch (_: IllegalArgumentException) {
        // Beyond a pole or the date line.
        emptyList()
    }
