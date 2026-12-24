package vu.linh.weather

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import android.os.SystemClock
import org.json.JSONException
import java.io.IOException
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class PhoneLocation(
    private val context: Context,
    private val get: (String) -> String = ::httpGet,
) {
    val isAllowedPrecisely: Boolean
        get() = context.checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED

    /** At least roughly, which is still good for a forecast. */
    val isAllowed: Boolean
        get() = context.checkSelfPermission(ACCESS_COARSE_LOCATION) == PERMISSION_GRANTED

    val isAllowedInBackground: Boolean
        get() = context.checkSelfPermission(ACCESS_BACKGROUND_LOCATION) == PERMISSION_GRANTED

    /** Where the phone is now, or null when that or its name can't be found. Blocking. */
    fun find(): Place? {
        val location = currentLocation() ?: return null
        val name = nameOf(location) ?: return null
        return name.at(location.latitude, location.longitude)
    }

    private fun currentLocation(): Location? {
        val manager = context.getSystemService(LocationManager::class.java)
        val provider =
            listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .firstOrNull(manager::isProviderEnabled) ?: return null
        return try {
            manager.awaitLocation(provider) ?: manager.getLastKnownLocation(provider)?.takeIf(::isRecent)
        } catch (_: SecurityException) {
            null
        }
    }

    @SuppressLint("MissingPermission") // The caller handles the refusal.
    private fun LocationManager.awaitLocation(provider: String): Location? {
        val found = CompletableFuture<Location?>()
        val cancel = CancellationSignal()
        getCurrentLocation(provider, cancel, Runnable::run, found::complete)
        return try {
            found.get(20, TimeUnit.SECONDS)
        } catch (_: TimeoutException) {
            cancel.cancel()
            null
        }
    }

    /** An older one may be from another city, which is worse than the place already saved. */
    private fun isRecent(location: Location): Boolean =
        SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos < TimeUnit.HOURS.toNanos(1)

    private fun nameOf(location: Location): PlaceName? =
        nameFromPhone(context, location.latitude, location.longitude) ?: nameFromWeb(location)

    private fun nameFromWeb(location: Location): PlaceName? {
        val language = Locale.getDefault().language
        return try {
            BigDataCloud.parsePlaceName(get(BigDataCloud.placeNameUrl(location.latitude, location.longitude, language)))
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
    }
}

/** The city that the phone says is there, as [placeName] writes it. Blocking. */
fun nameFromPhone(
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
