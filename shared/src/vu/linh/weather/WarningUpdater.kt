package vu.linh.weather

import android.content.Context
import java.io.File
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
        val feeds = mutableMapOf<String, CapFeeds>()

        // A folder for each country, because it keeps only the messages of the last one asked about.
        fun feedsOf(country: String) =
            feeds.getOrPut(country) {
                CapFeeds(File(context.cacheDir, "warnings/$country"), country, Locale.getDefault().language, now, get)
            }
        for ((place, favoriteIds) in store.idsToFetch) {
            val warnings =
                orNull {
                    when (val country = place.countryCode ?: countryCodeOf(place.area)) {
                        null -> emptyList()
                        in WeatherGov.WARNED_COUNTRIES -> WeatherGov.parseWarnings(get(WeatherGov.warningsUrl(place)))
                        else -> feedsOf(country).warningsAt(place)
                    }
                } ?: continue
            // The person may have changed the place meanwhile.
            val wantedIds = favoriteIds.filter { store.placesToFetch[it] == place }
            wantedIds.forEach { store.saveWarnings(place, warnings, it) }
            // Each at once, because the next can take long.
            WeatherWidget.redrawAll(context)
        }
    }
}
