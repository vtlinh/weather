package vu.linh.weather

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import java.time.Duration

/**
 * Hears where GPS finds the phone for any other app, such as a map, which costs no battery. [PhoneLocation] itself only
 * asks GPS for a minute at a time. When GPS sees nothing just then, the last city would stay, even after a long trip.
 */
class GpsListener : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val location = locationIn(intent) ?: return
        // One can still be on its way when the person turns following off.
        if (!WeatherStore(context).followsPhone) return
        if (PhoneLocation(context).believe(location)) RefreshJob.startNow(context)
    }

    private fun locationIn(intent: Intent): Location? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(LocationManager.KEY_LOCATION_CHANGED, Location::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(LocationManager.KEY_LOCATION_CHANGED)
        }

    companion object {
        private val AT_MOST_EVERY = Duration.ofMinutes(10)

        /**
         * Only when the person wants the phone's place, and until the phone restarts at the latest. Starting it again
         * changes nothing.
         */
        @SuppressLint("MissingPermission") // The refusal is handled.
        fun start(context: Context) {
            val manager = context.getSystemService(LocationManager::class.java)
            val store = WeatherStore(context)
            if (!store.followsPhone || !manager.hasProvider(LocationManager.GPS_PROVIDER)) return
            val request =
                LocationRequest
                    .Builder(LocationRequest.PASSIVE_INTERVAL)
                    .setMinUpdateIntervalMillis(AT_MOST_EVERY.toMillis())
                    .build()
            try {
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, request, listener(context))
            } catch (_: SecurityException) {
                // The person didn't allow it, or took that back.
            }
            // The person may have turned it off meanwhile.
            if (!store.followsPhone) stop(context)
        }

        fun stop(context: Context) =
            context.getSystemService(LocationManager::class.java).removeUpdates(listener(context))

        private fun listener(context: Context): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, GpsListener::class.java),
                // Mutable, because Android adds the location.
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
            )
    }
}
