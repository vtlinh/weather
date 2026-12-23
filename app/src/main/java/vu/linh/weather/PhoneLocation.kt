package vu.linh.weather

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import java.io.IOException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class PhoneLocation(
    private val context: Context,
) {
    val isAllowed: Boolean
        get() = context.checkSelfPermission(ACCESS_COARSE_LOCATION) == PERMISSION_GRANTED

    val isAllowedInBackground: Boolean
        get() = context.checkSelfPermission(ACCESS_BACKGROUND_LOCATION) == PERMISSION_GRANTED

    /** Where the phone is now, or null when it can't tell or may not say. Blocks for up to 20 seconds. */
    fun find(): Place? {
        val location = currentLocation() ?: return null
        return Place(nameOf(location), location.latitude, location.longitude)
    }

    private fun currentLocation(): Location? {
        val manager = context.getSystemService(LocationManager::class.java)
        val provider =
            listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .firstOrNull(manager::isProviderEnabled) ?: return null
        val found = CompletableFuture<Location?>()
        val cancel = CancellationSignal()
        return try {
            manager.getCurrentLocation(provider, cancel, Runnable::run, found::complete)
            found.get(20, TimeUnit.SECONDS) ?: manager.getLastKnownLocation(provider)
        } catch (_: TimeoutException) {
            cancel.cancel()
            manager.getLastKnownLocation(provider)
        } catch (_: SecurityException) {
            null
        }
    }

    private fun nameOf(location: Location): String {
        val address =
            try {
                // The replacement needs Android 13, and this already runs in the background.
                @Suppress("DEPRECATION")
                Geocoder(context).getFromLocation(location.latitude, location.longitude, 1)?.firstOrNull()
            } catch (_: IOException) {
                null
            }
        val city = address?.locality ?: address?.subAdminArea ?: address?.adminArea
        return joinName(city, address?.countryName).ifEmpty { context.getString(R.string.my_location) }
    }
}
