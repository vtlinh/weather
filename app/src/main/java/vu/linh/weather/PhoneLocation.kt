package vu.linh.weather

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.SystemClock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Only GPS says where the phone is. Android's quicker guess comes from the Wi-Fi networks and cell towers around it, and
 * can be another town, or on a ship another country.
 */
class PhoneLocation(
    private val context: Context,
    private val get: (String) -> String = ::httpGet,
    private val askGps: (PhoneLocation) -> Location? = { it.locationFromGps() },
) {
    private val store = WeatherStore(context)
    private val manager = context.getSystemService(LocationManager::class.java)

    /** Android lets nobody else ask GPS. */
    val isAllowed: Boolean
        get() = context.checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED

    val isAllowedInBackground: Boolean
        get() = context.checkSelfPermission(ACCESS_BACKGROUND_LOCATION) == PERMISSION_GRANTED

    /** Whether GPS found the phone within the last [time]. */
    fun isFoundWithin(time: Duration): Boolean {
        val now = Instant.now()
        return store.sureSpot?.let { it.at in now - time..now } == true
    }

    /**
     * Where GPS finds the phone now, or else where it last did, for this app or any other. Null when nobody knows, or when
     * it can't be named. Blocking.
     */
    fun find(): Place? {
        if (!isAllowed) return null
        lastKnown()?.let(::believe)
        if (!isFoundWithin(JUST_NOW)) askGps(this)?.let(::believe)
        if (isFoundWithin(JUST_NOW)) store.askedPhoneAt = Instant.now()
        val spot = store.sureSpot?.spot ?: return null
        // Also the last place again: its name may have been the best that could be had then.
        return placeNameAt(context, spot, get)?.at(spot)
    }

    /**
     * Takes in where GPS found the phone, also for another app, unless that is too rough or something newer is known. True
     * when the phone is elsewhere than the last place, which then is too far away for its weather.
     */
    fun believe(gps: Location): Boolean {
        if (!isPrecise(gps)) return false
        val now = Instant.now()
        // Not the location's own time, which some phones get wrong by years.
        val at = now - age(gps)
        // One from the future is from before the phone's clock was set back.
        if (store.sureSpot?.let { it.at > at && it.at <= now } == true) return false
        val spot = Spot(gps.latitude, gps.longitude)
        store.sureSpot = SureSpot(spot, at)
        return store.place?.let { it.spot.metersTo(spot) >= ELSEWHERE } ?: true
    }

    private fun isPrecise(gps: Location): Boolean = gps.hasAccuracy() && gps.accuracy <= PRECISE

    @SuppressLint("MissingPermission") // The refusal is handled.
    private fun lastKnown(): Location? =
        try {
            manager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
        } catch (_: SecurityException) {
            null
        }

    /** Its first good position can take a minute, and needs a view of the sky. Null without one. */
    internal fun locationFromGps(wait: Duration = Duration.ofMinutes(1)): Location? {
        if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) return null
        return try {
            awaitGps(wait)
        } catch (_: SecurityException) {
            null
        }
    }

    /** Not getCurrentLocation, which gives up after half a minute and takes the first position, however rough. */
    @SuppressLint("MissingPermission") // The caller handles the refusal.
    private fun awaitGps(wait: Duration): Location? {
        val found = CompletableFuture<Location>()
        val listener = LocationListener { if (isPrecise(it)) found.complete(it) }
        val request = LocationRequest.Builder(0).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build()
        manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, request, Runnable::run, listener)
        // Also when the search is given up meanwhile: GPS would stay on.
        return try {
            found.get(wait.toMillis(), TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            null
        } finally {
            manager.removeUpdates(listener)
        }
    }

    /** Never negative, though an emulator counts from another start than Android. */
    private fun age(location: Location): Duration =
        Duration.ofNanos((SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos).coerceAtLeast(0))

    private companion object {
        /** In meters, as the person wants it. */
        const val PRECISE = 1_000f

        /** In meters. Farther than to the other end of most cities. */
        const val ELSEWHERE = 20_000f

        /** No need to ask again: a car gets less than [PRECISE] farther meanwhile. */
        val JUST_NOW: Duration = Duration.ofSeconds(30)
    }
}
