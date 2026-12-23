package vu.linh.weather

import android.location.Location
import org.json.JSONArray
import org.json.JSONObject
import java.time.Duration
import java.time.Instant
import java.util.Locale
import kotlin.math.cos

/**
 * What airport weather stations see, from the free API of the US Aviation Weather Center, which covers the
 * world. Open-Meteo's "current" weather is a model's estimate and can show a storm where there is none.
 */
object WeatherStations {
    /** In degrees of latitude, a little more than [NEARBY_METERS]. */
    private const val SEARCH_MARGIN = 0.3

    /** Farther away, the sky is too often another one. */
    private const val NEARBY_METERS = 30_000f

    /** Stations report every hour, some every half hour. */
    private val RECENT = Duration.ofMinutes(100)

    fun url(place: Place): String {
        // Degrees of longitude get shorter toward the poles, where this stops short of dividing by zero.
        val margin = SEARCH_MARGIN / cos(Math.toRadians(place.latitude)).coerceAtLeast(0.1)
        return "https://aviationweather.gov/api/data/metar?format=json&bbox=%.2f,%.2f,%.2f,%.2f".format(
            Locale.ROOT,
            place.latitude - SEARCH_MARGIN,
            place.longitude - margin,
            place.latitude + SEARCH_MARGIN,
            place.longitude + margin,
        )
    }

    /** What the nearest station with a recent, usable report sees. Null when there is none. */
    fun parse(
        json: String,
        place: Place,
        now: Instant,
    ): Condition? {
        // With no station around, the answer is empty rather than an empty list.
        if (json.isBlank()) return null
        val reports = JSONArray(json)
        return List(reports.length(), reports::getJSONObject)
            .filter { Duration.between(Instant.ofEpochSecond(it.getLong("obsTime")), now) < RECENT }
            .map { it to metersBetween(place, it.getDouble("lat"), it.getDouble("lon")) }
            .filter { (_, meters) -> meters <= NEARBY_METERS }
            .sortedBy { (_, meters) -> meters }
            .firstNotNullOfOrNull { (report, _) -> conditionOf(report) }
    }

    private fun metersBetween(
        place: Place,
        latitude: Double,
        longitude: Double,
    ): Float {
        val meters = FloatArray(1)
        Location.distanceBetween(place.latitude, place.longitude, latitude, longitude, meters)
        return meters[0]
    }

    /** From the codes for weather, such as "-RA" for light rain, and for cloud cover. */
    private fun conditionOf(report: JSONObject): Condition? {
        // "VC" is weather in the vicinity, which isn't at the station.
        val weather = report.text("wxString").split(" ").filterNot { it.startsWith("VC") }

        fun sees(vararg codes: String) = weather.any { group -> codes.any { it in group } }
        val clouds = report.optJSONArray("clouds") ?: JSONArray()
        val covers = List(clouds.length()) { clouds.getJSONObject(it).text("cover") } + report.text("cover")
        return when {
            sees("TS") -> Condition.THUNDERSTORM
            sees("SN", "SG", "PL", "GS", "IC") -> Condition.SNOW
            weather.any { "RA" in it && !it.startsWith("-") } -> Condition.RAIN
            sees("RA", "DZ") -> Condition.LIGHT_RAIN
            sees("FG") -> Condition.FOG
            covers.any { it in setOf("BKN", "OVC", "OVX", "VV") } -> Condition.CLOUDY
            "SCT" in covers -> Condition.PARTLY_CLOUDY
            covers.any { it in setOf("FEW", "CLR", "SKC", "NSC", "NCD", "CAVOK") } -> Condition.CLEAR
            else -> null
        }
    }

    /** Not optString: it reads a JSON null as the word "null". */
    private fun JSONObject.text(key: String): String = if (isNull(key)) "" else getString(key)
}
