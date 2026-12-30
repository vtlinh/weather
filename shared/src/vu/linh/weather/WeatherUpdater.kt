package vu.linh.weather

import android.content.Context
import java.time.Duration
import java.time.Instant

object WeatherUpdater {
    // Together the five minutes after which the person wants it to give up.
    private val refreshes = OneAtATime(limit = Duration.ofMinutes(2))
    private val searches = OneAtATime(limit = Duration.ofMinutes(3))

    /**
     * Fetches the forecasts for the place last known and the favorites, and redraws the widgets. Blocking, but it never
     * waits for the phone to find itself, which [followPhone] does. False when one of them could not be fetched: trying
     * again may help. Without a place there is nothing to do.
     *
     * One at a time: a second one for the same places gets the first one's answer.
     */
    fun refresh(
        context: Context,
        get: (String) -> String = ::httpGet,
    ): Boolean {
        val store = WeatherStore(context)
        val lacksWeather = store.shownForecast?.covers(Instant.now()) != true
        // It says so where the weather will be.
        if (store.shown != null && lacksWeather) WeatherWidget.redrawAll(context, isRefreshing = true)
        val refreshed = refreshes.run(store.placesToFetch) { fetchAll(context, store, get) }
        // Also without a new forecast: the day or the age of the old one may have changed, and nothing is loading any more.
        WeatherWidget.redrawAll(context)
        return refreshed
    }

    /** Whether [refresh] is at work, in the app or in the background. */
    val isRefreshing: Boolean
        get() = refreshes.isRunning

    private fun fetchAll(
        context: Context,
        store: WeatherStore,
        get: (String) -> String,
    ): Boolean {
        // The main place is often one of the favorites, too.
        val idsByPlace = store.placesToFetch.entries.groupBy({ it.value }, { it.key })
        val refreshed =
            idsByPlace.map { (place, favoriteIds) ->
                val fetched = fetch(place, get)
                // The person may have changed the place while its answer was on its way.
                val wantedIds = favoriteIds.filter { store.placesToFetch[it] == place }
                if (fetched != null && wantedIds.isNotEmpty()) {
                    wantedIds.forEach { store.saveForecast(fetched, it) }
                    // Each at once: the next can take long, and nobody waits any more for one that comes after the limit.
                    WeatherWidget.redrawAll(context)
                }
                fetched != null && wantedIds == favoriteIds
            }
        return refreshed.all { it }
    }

    /**
     * Looks where the phone is, when the person wants its weather, and fetches that if it is somewhere else. Blocking,
     * for more than a minute when GPS has to be asked and sees nothing. False when no place is known yet, or the new one
     * has no forecast, which keeps the last one: trying again may help. One at a time, too.
     */
    fun followPhone(
        context: Context,
        get: (String) -> String = ::httpGet,
        find: () -> Place? = PhoneLocation(context, get)::find,
    ): Boolean {
        val store = WeatherStore(context)
        // Asked only once it runs, so that the person can't turn it off in between.
        return searches.run(null) { !store.followsPhone || fetchWhereFound(context, store, get, find()) }
    }

    /** For when the person no longer wants the phone's place. It also turns GPS off, which can be on for a minute. */
    fun stopLookingForPhone(context: Context) {
        GpsListener.stop(context)
        searches.stop()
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
        val isElsewhere = last == null || last.name != found.name || last.metersTo(found) > WeatherStore.SAME_WEATHER
        val fetched = if (isElsewhere) fetch(found, get) else null
        // The last place with its weather is worth more than a new one without, as at sea.
        if (isElsewhere && fetched == null && last != null) return false
        // The person may have picked a city meanwhile.
        if (!store.followsPhone) return true
        store.savePhonePlace(found)
        if (fetched != null) store.saveForecast(fetched)
        if (isElsewhere) WeatherWidget.redrawAll(context)
        return !isElsewhere || fetched != null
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
}
