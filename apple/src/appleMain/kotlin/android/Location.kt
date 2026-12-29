@file:Suppress("PackageDirectoryMismatch")

package android.location

import android.content.Context
import kotlinx.cinterop.useContents
import platform.CoreLocation.CLGeocoder
import platform.CoreLocation.CLLocation
import platform.CoreLocation.CLPlacemark
import platform.darwin.DISPATCH_TIME_NOW
import platform.darwin.dispatch_semaphore_create
import platform.darwin.dispatch_semaphore_signal
import platform.darwin.dispatch_semaphore_wait
import platform.darwin.dispatch_time

object Location {
    fun distanceBetween(
        latitude: Double,
        longitude: Double,
        otherLatitude: Double,
        otherLongitude: Double,
        meters: FloatArray,
    ) {
        meters[0] =
            CLLocation(latitude, longitude).distanceFromLocation(CLLocation(otherLatitude, otherLongitude)).toFloat()
    }
}

class Address internal constructor(
    private val place: CLPlacemark,
) {
    val adminArea: String? get() = place.administrativeArea
    val countryName: String? get() = place.country
    val countryCode: String? get() = place.ISOcountryCode
    val latitude: Double get() = place.location?.coordinate?.useContents { latitude } ?: 0.0
    val longitude: Double get() = place.location?.coordinate?.useContents { longitude } ?: 0.0

    fun hasLatitude() = place.location != null

    fun hasLongitude() = hasLatitude()

    fun getLocality(): String? = place.locality

    fun getSubLocality(): String? = place.subLocality

    fun getSubAdminArea(): String? = place.subAdministrativeArea

    /** The whole address in one line. */
    @Suppress("UNUSED_PARAMETER")
    fun getAddressLine(index: Int): String? =
        listOfNotNull(place.name, place.locality, place.administrativeArea, place.country)
            .distinct()
            .joinToString(", ")
            .ifEmpty { null }
}

/** Apple's names of places. Blocking. Its answers come on the main thread, so never ask from there. */
@Suppress("UNUSED_PARAMETER")
class Geocoder(
    context: Context,
) {
    fun getFromLocation(
        latitude: Double,
        longitude: Double,
        most: Int,
    ): List<Address>? =
        ask { answer -> reverseGeocodeLocation(CLLocation(latitude, longitude)) { found, _ -> answer(found) } }

    fun getFromLocationName(
        name: String,
        most: Int,
    ): List<Address>? = ask { answer -> geocodeAddressString(name) { found, _ -> answer(found) } }

    /** Null when Apple can't be asked, or not in time. */
    private fun ask(question: CLGeocoder.(answer: (List<*>?) -> Unit) -> Unit): List<Address>? {
        var found: List<Address>? = null
        val isAnswered = dispatch_semaphore_create(0)
        val geocoder = CLGeocoder()
        geocoder.question { places ->
            found = places?.map { Address(it as CLPlacemark) }
            dispatch_semaphore_signal(isAnswered)
        }
        dispatch_semaphore_wait(isAnswered, dispatch_time(DISPATCH_TIME_NOW, LONGEST_WAIT))
        return found
    }

    private companion object {
        /** In nanoseconds. */
        const val LONGEST_WAIT = 15_000_000_000
    }
}
