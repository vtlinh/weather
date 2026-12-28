package vu.linh.weather

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Address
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
import kotlin.math.cos
import kotlin.math.sin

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
     * or a bus, that can be another country. So it counts only near where GPS last found the phone, and after a few hours
     * GPS has to say so again: the networks of a ship can agree with a port it left. GPS often sees nothing indoors: then
     * the phone is still near where GPS last said, and a guess far from there counts only if GPS never said anything.
     */
    fun find(): Place? {
        if (!isAllowed) return null
        // Also another app's, however old: it is still the last that is known.
        lastKnown(LocationManager.GPS_PROVIDER)?.let(::believe)
        val guess = guess()?.toSpot()
        if (guess != null) store.askedPhoneAt = Instant.now()
        if (guess != null && isNearSure(guess) && !isGpsDue()) return guess.named()
        // Without a guess, the app may not be allowed to ask just now, as in the background.
        if (guess != null) store.askedGpsAt = Instant.now()
        val sure = askGps(this)
        if (sure != null) {
            store.askedPhoneAt = Instant.now()
            believe(sure)
            return sure.toSpot().named()
        }
        // Another app may have found the phone during that minute, so what GPS last said is read again.
        if (guess != null && isNearSure(guess)) return guess.named()
        val lastSure = store.sureSpot ?: return guess?.named()
        // The last place can be a newer guess near where GPS was sure, and is kept then.
        val isLastPlaceNewer = store.place?.let { isNearSure(it.spot) } == true && store.phonePlaceAt >= lastSure.at
        return if (isLastPlaceNewer) null else lastSure.spot.named()
    }

    private fun isNearSure(spot: Spot): Boolean = store.sureSpot?.let { it.spot.metersTo(spot) < NEAR } ?: false

    /** Whether GPS last found the phone long ago. Where it sees nothing, it isn't asked at every turn: that costs battery. */
    private fun isGpsDue(): Boolean {
        val now = Instant.now()
        return listOfNotNull(store.sureSpot?.at, store.askedGpsAt).none { it in now - SURE_FOR..now }
    }

    /**
     * Takes in where GPS found the phone, also for another app, unless something newer is known. Never a guess, or many
     * small moves would lead anywhere without GPS. True when the last place is far from there.
     */
    fun believe(gps: Location): Boolean {
        val now = Instant.now()
        // Not the location's own time, which some phones get wrong by years.
        val at = now - age(gps)
        // One from the future is from before the phone's clock was set back.
        if (store.sureSpot?.let { it.at > at && it.at <= now } == true) return false
        val spot = gps.toSpot()
        store.sureSpot = SureSpot(spot, at)
        return store.place?.let { it.spot.metersTo(spot) >= NEAR } ?: true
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

    private fun locationFrom(
        provider: String,
        await: () -> Location?,
    ): Location? =
        try {
            await()
        } catch (_: SecurityException) {
            null
        } ?: lastKnown(provider)?.takeIf(::isRecent)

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
    private fun isRecent(location: Location): Boolean = age(location) < Duration.ofHours(1)

    /** Never negative, though an emulator counts from another start than Android. */
    private fun age(location: Location): Duration =
        Duration.ofNanos((SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos).coerceAtLeast(0))

    private fun nameOf(spot: Spot): PlaceName? =
        nameFromPhone(context, spot.latitude, spot.longitude)
            ?: closestTown(spot.latitude, spot.longitude) { north, east -> addressesAt(context, north, east) }
            ?: nameFromWeb(spot)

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

        val SURE_FOR: Duration = Duration.ofHours(3)
    }
}

/** The city that the phone says is there, as [placeName] writes it. Blocking. */
fun nameFromPhone(
    context: Context,
    latitude: Double,
    longitude: Double,
): PlaceName? = placeName(addressesAt(context, latitude, longitude).orEmpty())

/**
 * The closest town to a position that has none itself, as off a coast. The phone only names a position, so [addressesAt]
 * is asked for some around it, farther and farther away. Null when there is no town within 50 miles, or when it can't
 * say. Blocking.
 */
fun closestTown(
    latitude: Double,
    longitude: Double,
    addressesAt: (Double, Double) -> List<Address>?,
): PlaceName? {
    for (kilometers in listOf(10, 25, 50, 80)) {
        val addresses =
            (0 until 360 step 45).flatMap { direction ->
                val angle = Math.toRadians(direction.toDouble())
                val north = kilometers * cos(angle) / KILOMETERS_PER_DEGREE
                val east = kilometers * sin(angle) / KILOMETERS_PER_DEGREE / cos(Math.toRadians(latitude))
                addressesAt(latitude + north, longitude + east) ?: return null
            }
        addresses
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
