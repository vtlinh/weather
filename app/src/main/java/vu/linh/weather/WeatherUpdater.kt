package vu.linh.weather

import android.content.Context
import org.json.JSONException
import java.io.IOException
import java.time.Instant

object WeatherUpdater {
    /**
     * Fetches the forecast for the place the person wants and redraws the widgets. Blocking. False when
     * the person chose a place but it could not be found or its forecast not fetched: trying again may help.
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
        store.homeWhenAway?.let { home ->
            val fetchedHome = fetch(home, get)
            if (fetchedHome != null && store.home == home) store.saveHomeForecast(fetchedHome)
        }
        // Also without a new forecast: the day or the age of the old one may have changed.
        WeatherWidget.redrawAll(context)
        return refreshed || (place == null && !store.followsPhone)
    }

    private fun fetch(
        place: Place,
        get: (String) -> String,
    ): FetchedForecast? =
        try {
            val json = get(OpenMeteo.forecastUrl(place))
            OpenMeteo.parseForecast(json)
            val now = Instant.now()
            FetchedForecast(place.name, json, now, observe(place, now, get))
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }

    /** Null without a weather station nearby, and also when it can't be asked: the forecast is enough. */
    private fun observe(
        place: Place,
        now: Instant,
        get: (String) -> String,
    ): Condition? =
        try {
            WeatherStations.parse(get(WeatherStations.url(place)), place, now)
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
}
