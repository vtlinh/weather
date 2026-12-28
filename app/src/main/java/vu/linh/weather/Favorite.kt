package vu.linh.weather

import org.json.JSONObject

/** A place that the person saved. */
data class Favorite(
    /** Tells it apart for as long as it exists, whatever it is called and wherever it is. */
    val id: Int,
    /** What the person calls it, such as "Home". Can be blank. */
    val label: String,
    val city: City,
) {
    val name: String
        get() = label.ifBlank { city.place.name }

    fun toJson(): JSONObject =
        JSONObject()
            .put("id", id)
            .put("label", label)
            .put("place", city.place.toJson())
            .put("address", city.fullName)

    companion object {
        fun fromJson(json: JSONObject) =
            Favorite(
                id = json.getInt("id"),
                label = json.getString("label"),
                city = City(Place.fromJson(json.getJSONObject("place")), json.getString("address")),
            )
    }
}

/** One of the places that the widget shows in turn. */
data class WidgetPlace(
    /** What the widget calls it. */
    val name: String,
    val place: Place,
    /** Null for where the phone is or the picked city, also while that has the name of a favorite around it. */
    val favoriteId: Int?,
)
