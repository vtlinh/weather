package vu.linh.weather

import android.content.Context

/** Every airport with scheduled flights, and the area that counts as being at it: see `scripts/airports.py`. */
object Airports {
    fun nameAt(
        context: Context,
        spot: Spot,
    ): String? {
        val airports =
            context.resources
                .openRawResource(
                    R.raw.airports,
                ).use { it.readBytes() }
                .decodeToString()
                .trimEnd()
        return airports
            .lineSequence()
            .map { it.split('\t') }
            .find { (name, corners) -> areaOf(corners).contains(Place(name, spot.latitude, spot.longitude)) }
            ?.first()
    }

    private fun areaOf(corners: String) =
        Area.Polygon(
            corners.split(' ').chunked(2) { (latitude, longitude) ->
                latitude.toDouble() to
                    longitude.toDouble()
            },
        )
}
