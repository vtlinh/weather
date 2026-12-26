package vu.linh.weather

import android.content.Context
import org.json.JSONException
import java.io.IOException
import java.time.Duration
import java.time.Instant

object WeatherUpdater {
    // Together the five minutes after which the person wants it to give up.
    private val refreshes = OneAtATime(limit = Duration.ofMinutes(2))
    private val searches = OneAtATime(limit = Duration.ofMinutes(3))

    /**
     * Fetches the forecast for the place last known and redraws the widgets. Blocking, but it never waits for the phone
     * to find itself, which [followPhone] does. False when the forecast there or at home could not be fetched: trying
     * again may help. Without a place there is nothing to do.
     *
     * One at a time: a second one for the same places gets the first one's answer.
     */
    fun refresh(
        context: Context,
        get: (String) -> String = ::httpGet,
    ): Boolean {
        val store = WeatherStore(context)
        return refreshes.run(store.place to store.homeWhenAway) { fetchAll(context, store, get) }
    }

    private fun fetchAll(
        context: Context,
        store: WeatherStore,
        get: (String) -> String,
    ): Boolean {
        val place = store.place
        val fetched = place?.let { fetch(it, get) }
        // The person may have picked another place while this one's answer was on its way.
        val refreshed = fetched != null && store.place == place
        if (refreshed) store.saveForecast(fetched)
        val home = store.homeWhenAway
        val fetchedHome = home?.let { fetch(it, get) }
        if (fetchedHome != null && store.home?.place == home) store.saveHomeForecast(fetchedHome)
        // Also without a new forecast: the day or the age of the old one may have changed.
        WeatherWidget.redrawAll(context)
        return place == null || (refreshed && (home == null || fetchedHome != null))
    }

    /**
     * Looks where the phone is, when the person wants its weather, and fetches that if it is somewhere else. Blocking,
     * for more than a minute when GPS has to be asked and sees nothing. False when no place is known yet, or the new one
     * has no forecast: trying again may help. One at a time, too.
     */
    fun followPhone(
        context: Context,
        get: (String) -> String = ::httpGet,
        find: () -> Place? = PhoneLocation(context, get)::find,
    ): Boolean {
        val store = WeatherStore(context)
        if (!store.followsPhone) return true
        return searches.run(null) { fetchWhereFound(context, store, get, find()) }
    }

    private fun fetchWhereFound(
        context: Context,
        store: WeatherStore,
        get: (String) -> String,
        found: Place?,
    ): Boolean {
        // The person may have picked a city meanwhile.
        if (!store.followsPhone) return true
        val last = store.place
        if (found == null) return last != null
        store.savePhonePlace(found)
        val isElsewhere = last == null || last.name != found.name || last.metersTo(found) > ELSEWHERE
        return !isElsewhere || refresh(context, get)
    }

    /** In meters. Forecasts are for squares of a kilometer or more. */
    private const val ELSEWHERE = 1_000f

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
