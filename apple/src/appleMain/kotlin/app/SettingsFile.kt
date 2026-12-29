package vu.linh.weather

import android.content.Context
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * The person's settings and places as one text, which another Mac can take in. The widget may only read the app's own
 * folder, and what is there goes on being what both use.
 */
internal class SettingsFile(
    private val context: Context,
    private val store: WeatherStore,
) {
    private val preferences = context.getSharedPreferences("weather", Context.MODE_PRIVATE)

    private fun settings(): Map<String, String> =
        preferences.all.entries
            .mapNotNull { (key, value) -> value?.takeIf { isSetting(key) }?.let { key to it } }
            .toMap()

    /** [own] is saved too, under [MAC]. */
    fun write(own: Map<String, Boolean>): String {
        val all =
            settings().mapValues { readable(it.value) } + (MAC to JsonObject(own.mapValues { JsonPrimitive(it.value) }))
        return FORMAT.encodeToString(
            JsonElement.serializer(),
            JsonObject(
                all.entries.sortedBy { it.key }.associate {
                    it.key to
                        it.value
                },
            ),
        ) +
            "\n"
    }

    /** Takes in [text] and gives back what was under [MAC]. Leaves out what makes no sense, and all when nothing does: null. */
    fun read(text: String): Map<String, Boolean>? {
        val all =
            try {
                Json.parseToJsonElement(text) as? JsonObject
            } catch (_: SerializationException) {
                null
            } ?: return null
        val old = settings()
        val new =
            all.filterKeys(::isSetting).mapValues { (_, value) ->
                (value as? JsonPrimitive)?.content
                    ?: value.toString()
            }
        // The favorites first, because another setting names one of them.
        for (key in (old.keys + new.keys).sortedBy { it != "favorites" }) {
            if (old[key] == new[key]) continue
            save(key, new[key])
            if (!isUsable()) save(key, old[key])
        }
        return (all[MAC] as? JsonObject)
            .orEmpty()
            .mapNotNull { (key, value) -> (value as? JsonPrimitive)?.booleanOrNull?.let { key to it } }
            .toMap()
    }

    private fun save(
        key: String,
        value: String?,
    ) = preferences.edit().putString(key, value).apply()

    /** Whether everything can be read as it is now. */
    private fun isUsable(): Boolean =
        try {
            store.places
            store.idShownWhenAway
            (Setting.allOf(context, store) + Setting.shownWhenAway(context, store)).all {
                it.choices.isEmpty() || it.chosen in it.choices.indices
            }
        } catch (_: RuntimeException) {
            false
        }

    private companion object {
        /** What only the Mac has. */
        const val MAC = "mac"

        /** What the names of everything begin with that the app found out by itself. */
        val FOUND_OUT =
            listOf(
                "forecast",
                "us_hours",
                "observed",
                "warnings",
                "favorite_",
                "told_of_",
                "phone_place",
                "sure_spot",
                "asked_",
            )

        val FORMAT = Json { prettyPrint = true }

        fun isSetting(key: String) = key != MAC && FOUND_OUT.none(key::startsWith)

        /** A number, a switch, a place or a list as such, and not as a text. */
        fun readable(value: String): JsonElement {
            val isMore =
                value.toLongOrNull() != null || value.toBooleanStrictOrNull() != null ||
                    value.firstOrNull() in setOf('{', '[')
            return if (isMore) Json.parseToJsonElement(value) else JsonPrimitive(value)
        }
    }
}
