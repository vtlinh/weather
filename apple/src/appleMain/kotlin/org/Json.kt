@file:Suppress("PackageDirectoryMismatch")

package org.json

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull

class JSONException(
    message: String?,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

private fun parse(text: String): JsonElement =
    try {
        Json.parseToJsonElement(text)
    } catch (e: SerializationException) {
        throw JSONException(e.message, e)
    }

private fun toElement(value: Any?): JsonElement =
    when (value) {
        null -> JsonNull
        is JsonElement -> value
        is JSONObject -> value.toElement()
        is JSONArray -> value.toElement()
        is Number -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        else -> JsonPrimitive(value.toString())
    }

private fun wrong(what: Any): Nothing = throw JSONException("No fitting value for $what")

private fun JsonElement?.known() = takeUnless { it is JsonNull }

private fun JsonElement?.number() = (this as? JsonPrimitive)?.doubleOrNull

class JSONObject private constructor(
    private val values: MutableMap<String, JsonElement>,
) {
    constructor() : this(mutableMapOf())

    constructor(text: String) : this(parse(text))

    constructor(values: Map<*, *>) : this(
        values.entries.associateTo(mutableMapOf<String, JsonElement>()) { it.key.toString() to toElement(it.value) },
    )

    internal constructor(element: JsonElement) : this(
        (element as? JsonObject)?.toMutableMap() ?: wrong("an object"),
    )

    internal fun toElement() = JsonObject(values)

    override fun toString() = toElement().toString()

    /** As on Android, null takes away what was there. */
    fun put(
        key: String,
        value: Any?,
    ) = apply { if (value == null) values.remove(key) else values[key] = toElement(value) }

    fun opt(key: String): Any? = values[key]

    fun isNull(key: String): Boolean = values[key].known() == null

    fun keys(): Iterator<String> = values.keys.iterator()

    fun getString(key: String): String = (values[key] as? JsonPrimitive)?.content ?: wrong(key)

    fun optString(key: String): String = (values[key] as? JsonPrimitive)?.content.orEmpty()

    fun getDouble(key: String): Double = values[key].number() ?: wrong(key)

    fun optDouble(
        key: String,
        fallback: Double = Double.NaN,
    ): Double = values[key].number() ?: fallback

    fun getInt(key: String): Int = getDouble(key).toInt()

    fun optInt(key: String): Int = values[key].number()?.toInt() ?: 0

    fun getLong(key: String): Long = (values[key] as? JsonPrimitive)?.content?.toLongOrNull() ?: getDouble(key).toLong()

    fun optLong(key: String): Long = if (values[key].number() == null) 0 else getLong(key)

    fun getBoolean(key: String): Boolean = (values[key] as? JsonPrimitive)?.booleanOrNull ?: wrong(key)

    fun getJSONObject(key: String): JSONObject = optJSONObject(key) ?: wrong(key)

    fun optJSONObject(key: String): JSONObject? = (values[key] as? JsonObject)?.let { JSONObject(it as JsonElement) }

    fun getJSONArray(key: String): JSONArray = optJSONArray(key) ?: wrong(key)

    fun optJSONArray(key: String): JSONArray? = (values[key] as? JsonArray)?.let { JSONArray(it as JsonElement) }
}

class JSONArray private constructor(
    private val values: MutableList<JsonElement>,
) {
    constructor() : this(mutableListOf<JsonElement>())

    constructor(text: String) : this(parse(text))

    constructor(values: Collection<Any?>) : this(values.map(::toElement).toMutableList())

    internal constructor(element: JsonElement) : this(
        (element as? JsonArray)?.toMutableList() ?: wrong("a list"),
    )

    internal fun toElement() = JsonArray(values)

    override fun toString() = toElement().toString()

    fun put(value: Any?) = apply { values += toElement(value) }

    fun length(): Int = values.size

    fun isNull(index: Int): Boolean = values.getOrNull(index).known() == null

    fun getString(index: Int): String = (values.getOrNull(index) as? JsonPrimitive)?.content ?: wrong(index)

    fun getDouble(index: Int): Double = values.getOrNull(index).number() ?: wrong(index)

    fun optDouble(index: Int): Double = values.getOrNull(index).number() ?: Double.NaN

    fun getInt(index: Int): Int = getDouble(index).toInt()

    fun optInt(index: Int): Int = values.getOrNull(index).number()?.toInt() ?: 0

    fun getJSONObject(index: Int): JSONObject = JSONObject(values.getOrNull(index) ?: wrong(index))
}
