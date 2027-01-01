package vu.linh.weather

import org.json.JSONArray
import org.json.JSONObject

/** Not optString, which reads a JSON null as the word "null". */
fun JSONObject.text(key: String): String? = if (isNull(key)) null else getString(key).ifBlank { null }

fun JSONArray.objects(): List<JSONObject> = List(length(), ::getJSONObject)
