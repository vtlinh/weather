package vu.linh.weather

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import android.os.SystemClock
import org.json.JSONException
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class PhoneLocation(
    private val context: Context,
    private val get: (String) -> String = ::httpGet,
    private val askGps: (PhoneLocation) -> Location? = PhoneLocation::locationFromGps,
) {
    private val store = WeatherStore(context)
    private val manager = context.getSystemService(LocationManager::class.java)

    val isAllowedPrecisely: Boolean
        get() = context.checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED

    /** At least roughly, which is still good for a forecast. */
    val isAllowed: Boolean
        get() = context.checkSelfPermission(ACCESS_COARSE_LOCATION) == PERMISSION_GRANTED

    val isAllowedInBackground: Boolean
        get() = context.checkSelfPermission(ACCESS_BACKGROUND_LOCATION) == PERMISSION_GRANTED

    /**
     * Where the phone is now. Null when the last place is still the best there is, because nothing else can be found,
     * named or trusted. Blocking.
     *
     * The phone's quick guess comes from the Wi-Fi networks around it, and says where those once were. On a ship, a train
     * or a bus, that can be another country. So it counts only near where GPS last found the phone. GPS often sees
     * nothing indoors: then the phone is still near where GPS last said, and a guess far from there counts only if GPS
     * never said anything.
     */
    fun find(): Place? {
        if (!isAllowed) return null
        val guess = guess()?.toSpot()
        val lastSure = store.sureSpot
        val isNearLastSure = guess != null && lastSure != null && lastSure.metersTo(guess) < NEAR
        if (guess != null) store.askedPhoneAt = Instant.now()
        if (isNearLastSure) return guess.named()
        val sure = askGps(this)?.toSpot()
        if (sure != null) {
            store.askedPhoneAt = Instant.now()
            // Never a guess, or many small moves would lead anywhere without GPS.
            store.sureSpot = sure
        }
        val isLastPlaceNear = lastSure != null && store.place?.let { it.spot.metersTo(lastSure) < NEAR } ?: false
        // The last place can be a newer guess near where GPS was sure, so it is kept.
        if (sure == null && isLastPlaceNear) return null
        return (sure ?: lastSure ?: guess)?.named()
    }

    /**
     * Takes in where GPS found the phone for another app. True when the last place is far from there. Android begins
     * with the last position it has, which can be from days ago.
     */
    fun believe(gps: Location): Boolean {
        if (!isRecent(gps)) return false
        val sure = gps.toSpot()
        store.sureSpot = sure
        return store.place?.let { it.spot.metersTo(sure) >= NEAR } ?: true
    }

    private fun Spot.named(): Place? = nameOf(this)?.at(latitude, longitude)

    private fun guess(): Location? =
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .firstOrNull(manager::isProviderEnabled)
            ?.let { provider -> locationFrom(provider) { awaitGuess(provider) } }

    /** Its first position can take a minute, and needs a view of the sky. */
    private fun locationFromGps(): Location? {
        if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) return null
        return locationFrom(LocationManager.GPS_PROVIDER) { awaitGps() }
    }

    @SuppressLint("MissingPermission") // The refusal is handled.
    private fun locationFrom(
        provider: String,
        await: () -> Location?,
    ): Location? =
        try {
            await() ?: manager.getLastKnownLocation(provider)?.takeIf(::isRecent)
        } catch (_: SecurityException) {
            null
        }

    @SuppressLint("MissingPermission") // The caller handles the refusal.
    private fun awaitGuess(provider: String): Location? {
        val found = CompletableFuture<Location?>()
        val cancel = CancellationSignal()
        manager.getCurrentLocation(provider, cancel, Runnable::run, found::complete)
        return try {
            found.within(Duration.ofSeconds(20))
        } finally {
            cancel.cancel()
        }
    }

    /** Not getCurrentLocation, which gives up after half a minute. */
    @SuppressLint("MissingPermission") // The caller handles the refusal.
    private fun awaitGps(): Location? {
        val found = CompletableFuture<Location?>()
        val listener = LocationListener(found::complete)
        val request = LocationRequest.Builder(0).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build()
        manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, request, Runnable::run, listener)
        // Also when the search is given up meanwhile: GPS would stay on.
        return try {
            found.within(Duration.ofMinutes(1))
        } finally {
            manager.removeUpdates(listener)
        }
    }

    private fun CompletableFuture<Location?>.within(time: Duration): Location? =
        try {
            get(time.toMillis(), TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            null
        }

    private val Place.spot get() = Spot(latitude, longitude)

    private fun Location.toSpot() = Spot(latitude, longitude)

    private fun Spot.metersTo(other: Spot): Float = metersBetween(latitude, longitude, other.latitude, other.longitude)

    /** An older one may be from another city, which is worse than the place already saved. */
    private fun isRecent(location: Location): Boolean =
        SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos < TimeUnit.HOURS.toNanos(1)

    private fun nameOf(spot: Spot): PlaceName? =
        nameFromPhone(context, spot.latitude, spot.longitude) ?: nameFromWeb(spot)

    private fun nameFromWeb(spot: Spot): PlaceName? {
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

    private companion object {
        /** In meters. Farther than the phone's guesses are usually off, and than a day's ways. */
        const val NEAR = 100_000f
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
