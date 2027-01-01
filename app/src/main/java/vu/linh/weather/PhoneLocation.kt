package vu.linh.weather

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.location.LocationRequest
import android.os.CancellationSignal
import android.os.SystemClock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class PhoneLocation(
    private val context: Context,
    private val get: (String) -> String = ::httpGet,
    private val askGps: (PhoneLocation) -> Location? = { it.locationFromGps() },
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
     * or a bus, that can be another country. So it counts only near where GPS last found the phone, and after a few hours
     * GPS has to say so again: the networks of a ship can agree with a port it left. GPS often sees nothing indoors: then
     * the phone is still near where GPS last said, and a guess far from there counts only if GPS never said anything.
     *
     * GPS also has to say so when the guess is only a rough one, as from a cell tower, or when the person [isAsking]:
     * then the place in view is probably wrong.
     */
    fun find(isAsking: Boolean = false): Place? {
        if (!isAllowed) return null
        // Also another app's, however old: it is still the last that is known.
        lastKnown(LocationManager.GPS_PROVIDER)?.let(::believe)
        val guessed = guess()
        val guess = guessed?.toSpot()
        val margin = guessed?.let(::marginOf) ?: 0f
        if (guess != null) store.askedPhoneAt = Instant.now()
        val isPrecise = margin <= PRECISE
        if (guess != null && isNearSure(guess) && isPrecise && !isAsking && !isGpsDue()) return guess.named()
        // Without a guess, the app may not be allowed to ask just now, as in the background.
        if (guess != null) store.askedGpsAt = Instant.now()
        val sure = askGps(this)
        if (sure != null) {
            store.askedPhoneAt = Instant.now()
            believe(sure)
            return sure.toSpot().named()
        }
        // Another app may have found the phone during that minute, so what GPS last said is read again.
        val lastSure = store.sureSpot ?: return guess?.named()
        // The last place can be a newer guess near where GPS was sure, and is kept then.
        val newerPlace = store.place?.spot?.takeIf { isNearSure(it) && store.phonePlaceAt >= lastSure.at }
        val last = newerPlace ?: lastSure.spot
        // A rough guess around the last place says nothing new, and its middle can be off a coast.
        if (guess != null && isNearSure(guess) && (isPrecise || guess.metersTo(last) > margin)) return guess.named()
        return if (newerPlace != null) null else last.named()
    }

    /** Just after GPS found the phone, it can't be far from there. */
    private fun isNearSure(spot: Spot): Boolean {
        val sure = store.sureSpot ?: return false
        val now = Instant.now()
        val isJustFound = sure.at in now - JUST_FOUND_FOR..now
        return sure.spot.metersTo(spot) < if (isJustFound) ELSEWHERE else NEAR
    }

    /** Whether GPS last found the phone long ago. Where it sees nothing, it isn't asked at every turn: that costs battery. */
    private fun isGpsDue(): Boolean {
        val now = Instant.now()
        return listOfNotNull(store.sureSpot?.at, store.askedGpsAt).none { it in now - SURE_FOR..now }
    }

    /**
     * Takes in where GPS found the phone, also for another app, unless something newer is known. Never a guess, or many
     * small moves would lead anywhere without GPS. True when the phone is elsewhere than the last place, which then is
     * too far away for its weather.
     */
    fun believe(gps: Location): Boolean {
        val now = Instant.now()
        // Not the location's own time, which some phones get wrong by years.
        val at = now - age(gps)
        // One from the future is from before the phone's clock was set back.
        if (store.sureSpot?.let { it.at > at && it.at <= now } == true) return false
        val spot = gps.toSpot()
        store.sureSpot = SureSpot(spot, at)
        return store.place?.let { it.spot.metersTo(spot) >= ELSEWHERE } ?: true
    }

    private fun Spot.named(): Place? = placeNameAt(context, this, get)?.at(this)

    private fun guess(): Location? =
        listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER)
            .firstOrNull(manager::isProviderEnabled)
            ?.let { provider -> unlessRefused { awaitGuess(provider) } ?: lastKnown(provider)?.takeIf(::isRecent) }

    /**
     * Its first position can take a minute, and needs a view of the sky. Null without a new one: the last one is no better
     * than a guess of now, and [find] has taken it in already.
     */
    internal fun locationFromGps(wait: Duration = Duration.ofMinutes(1)): Location? {
        if (!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) return null
        return unlessRefused { awaitGps(wait) }
    }

    private fun unlessRefused(ask: () -> Location?): Location? =
        try {
            ask()
        } catch (_: SecurityException) {
            null
        }

    @SuppressLint("MissingPermission") // The refusal is handled.
    private fun lastKnown(provider: String): Location? =
        try {
            manager.getLastKnownLocation(provider)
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
    private fun awaitGps(wait: Duration): Location? {
        val found = CompletableFuture<Location?>()
        val listener = LocationListener(found::complete)
        val request = LocationRequest.Builder(0).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY).build()
        manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, request, Runnable::run, listener)
        // Also when the search is given up meanwhile: GPS would stay on.
        return try {
            found.within(wait)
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

    /** In meters, how far from there the phone can be: by what the phone says, and by the way since then. */
    private fun marginOf(guess: Location): Float = guess.accuracy + age(guess).seconds * METERS_PER_SECOND

    private fun Location.toSpot() = Spot(latitude, longitude)

    /** An older one may be from another city, which is worse than the place already saved. */
    private fun isRecent(location: Location): Boolean = age(location) < Duration.ofHours(1)

    /** Never negative, though an emulator counts from another start than Android. */
    private fun age(location: Location): Duration =
        Duration.ofNanos((SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos).coerceAtLeast(0))

    private companion object {
        /** In meters. Farther than the phone's guesses are usually off, and than a day's ways. */
        const val NEAR = 100_000f

        /** In meters. Farther than to the other end of most cities, and than most cars get in [JUST_FOUND_FOR]. */
        const val ELSEWHERE = 20_000f

        /** In meters. Wi-Fi networks are this good, but cell towers often aren't. */
        const val PRECISE = 1_000f

        /** Of a car on a highway. */
        const val METERS_PER_SECOND = 30f

        val JUST_FOUND_FOR: Duration = Duration.ofMinutes(10)

        val SURE_FOR: Duration = Duration.ofHours(3)
    }
}
