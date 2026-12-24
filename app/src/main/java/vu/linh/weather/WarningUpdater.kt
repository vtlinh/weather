package vu.linh.weather

import android.content.Context
import org.json.JSONException
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.Locale

object WarningUpdater {
    /**
     * Fetches the official warnings for the place that the person wants, and shows them in the widgets. Blocking, and
     * slow the first time in a country that has many. When it can't, those already known stay until they end.
     */
    @Synchronized
    fun refresh(
        context: Context,
        now: Instant = Instant.now(),
        get: (String) -> String = ::httpGet,
    ) {
        val store = WeatherStore(context)
        val place = store.place ?: return
        val feeds = CapFeeds(File(context.cacheDir, "warnings"), get)
        val warnings =
            try {
                when (val country = place.countryCode ?: countryCodeOf(place.area)) {
                    null -> emptyList()
                    in WeatherGov.WARNED_COUNTRIES -> WeatherGov.parseWarnings(get(WeatherGov.warningsUrl(place)))
                    else -> feeds.warningsAt(place, country, Locale.getDefault().language, now)
                }
            } catch (_: IOException) {
                return
            } catch (_: JSONException) {
                return
            }
        store.saveWarnings(place, warnings)
        WeatherWidget.redrawAll(context)
    }
}
