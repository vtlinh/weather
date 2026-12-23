package vu.linh.weather

import android.content.Context
import org.json.JSONException
import java.io.IOException
import java.time.Instant

object WeatherUpdater {
    /**
     * Fetches the forecast for the place the person wants and redraws the widgets. Blocking. False when
     * the person chose a place but it could not be found, or its forecast or home's not fetched: trying again may help.
     *
     * One at a time, so that a slow answer for a place the person has left never lands on top of the new one.
     */
    @Synchronized
    fun refresh(
        context: Context,
        get: (String) -> String = ::httpGet,
    ): Boolean {
        val store = WeatherStore(context)
        if (store.followsPhone) PhoneLocation(context, get).find()?.let(store::savePhonePlace)
        val place = store.place
        val fetched = place?.let { fetch(it, get) }
        // The person may have picked another place while this one's answer was on its way.
        val refreshed = fetched != null && store.place == place
        if (refreshed) store.saveForecast(fetched)
        val home = store.homeWhenAway
        val fetchedHome = home?.let { fetch(it, get) }
        if (fetchedHome != null && store.home == home) store.saveHomeForecast(fetchedHome)
        // Also without a new forecast: the day or the age of the old one may have changed.
        WeatherWidget.redrawAll(context)
        if (place == null) return !store.followsPhone
        return refreshed && (home == null || fetchedHome != null)
    }

    private fun fetch(
        place: Place,
        get: (String) -> String,
    ): FetchedForecast? =
        orNull {
            val json = get(OpenMeteo.forecastUrl(place))
            OpenMeteo.parseForecast(json)
            val now = Instant.now()
            FetchedForecast(
                placeName = place.name,
                json = json,
                fetchedAt = now,
                // Null without a weather station nearby, and also when it can't be asked: the forecast is enough.
                observed = orNull { WeatherStations.parse(get(WeatherStations.url(place)), place, now) },
                usHours = if (place.isInUnitedStates) orNull { usHours(place, get) } else null,
            )
        }

    private fun usHours(
        place: Place,
        get: (String) -> String,
    ): String {
        val hours = WeatherGov.trim(get(WeatherGov.hoursUrl(get(WeatherGov.squareUrl(place)))))
        WeatherGov.parseHours(hours)
        return hours
    }

    /** Null when [ask] can't get its answer or read it. */
    private fun <T> orNull(ask: () -> T?): T? =
        try {
            ask()
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
}
