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
        val warnings =
            try {
                if (place.isInUnitedStates) {
                    WeatherGov.parseWarnings(get(WeatherGov.warningsUrl(place)))
                } else {
                    val folder = File(context.cacheDir, "warnings")
                    CapFeeds(folder, get).warningsAt(place, Locale.getDefault().language, now)
                }
            } catch (_: IOException) {
                return
            } catch (_: JSONException) {
                return
            }
        // The person may have picked another place meanwhile.
        if (store.place != place) return
        store.warnings = warnings
        WeatherWidget.redrawAll(context)
    }
}
