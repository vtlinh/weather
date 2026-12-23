package vu.linh.weather

import android.content.Context
import android.location.Geocoder
import java.io.IOException
import java.util.Locale

/** Places with that address, from the phone, or cities with that name when it knows none. Blocking. */
fun findAddress(
    context: Context,
    address: String,
    get: (String) -> String = ::httpGet,
): List<City> {
    val found =
        try {
            // The replacement needs Android 13, and this already runs in the background.
            @Suppress("DEPRECATION")
            Geocoder(context).getFromLocationName(address, 5).orEmpty()
        } catch (_: IOException) {
            emptyList()
        }
    val places =
        found.mapNotNull {
            val name = placeName(listOf(it)) ?: return@mapNotNull null
            City(Place(name, it.latitude, it.longitude), fullName = it.getAddressLine(0) ?: name)
        }
    return places.ifEmpty { findCities(address, get) }
}

/** Blocking. */
fun findCities(
    name: String,
    get: (String) -> String = ::httpGet,
): List<City> = OpenMeteo.parseCities(get(OpenMeteo.citySearchUrl(name, Locale.getDefault().language)))
