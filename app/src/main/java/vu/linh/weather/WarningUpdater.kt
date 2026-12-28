package vu.linh.weather

import android.content.Context
import org.json.JSONException
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.Locale

object WarningUpdater {
    /**
     * Fetches the official warnings for the places that the person wants, and shows them in the widgets. Blocking, and
     * slow the first time in a country that has many. When it can't, those already known stay until they end.
     */
    @Synchronized
    fun refresh(
        context: Context,
        now: Instant = Instant.now(),
        get: (String) -> String = ::httpGet,
    ) {
        val store = WeatherStore(context)
        for ((favoriteId, place) in store.placesToFetch) {
            val warnings = warningsAt(place, context, now, get) ?: continue
            // The person may have changed the place meanwhile.
            if (store.placesToFetch[favoriteId] == place) store.saveWarnings(place, warnings, favoriteId)
            // Each at once, because the next can take long.
            WeatherWidget.redrawAll(context)
        }
    }

    /** Null when it can't get them. */
    private fun warningsAt(
        place: Place,
        context: Context,
        now: Instant,
        get: (String) -> String,
    ): List<Warning>? =
        try {
            when (val country = place.countryCode ?: countryCodeOf(place.area)) {
                null -> {
                    emptyList()
                }

                in WeatherGov.WARNED_COUNTRIES -> {
                    WeatherGov.parseWarnings(get(WeatherGov.warningsUrl(place)))
                }

                else -> {
                    // A folder for each country, because it keeps only the messages of the last one asked about.
                    CapFeeds(File(context.cacheDir, "warnings/$country"), get)
                        .warningsAt(place, country, Locale.getDefault().language, now)
                }
            }
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
}
