// What the shared code asks Android for: texts and colors, the settings, and where to keep files.
@file:Suppress("PackageDirectoryMismatch")

package android.content

import android.content.res.Resources
import android.graphics.drawable.Drawable
import org.json.JSONObject
import java.io.File
import java.io.IOException

/**
 * Where the app keeps what it knows ([folder]), and how the device is set up. The app and its widget share the folder,
 * so nothing of it is held in memory.
 */
class Context(
    val folder: File,
    val resources: Resources,
) {
    val packageName = "vu.linh.weather"
    val cacheDir = File(folder, "cache")

    fun getString(
        id: Int,
        vararg values: Any?,
    ): String = resources.textOf(id).let { if (values.isEmpty()) it else fillIn(it, values) }

    fun getText(id: Int): CharSequence = getString(id)

    fun getColor(id: Int): Int = resources.colorOf(id)

    fun getDrawable(id: Int): Drawable? = resources.drawableOf(id)

    @Suppress("UNUSED_PARAMETER")
    fun getSharedPreferences(
        name: String,
        mode: Int,
    ) = SharedPreferences(File(folder, "$name.json"))

    companion object {
        const val MODE_PRIVATE = 0
    }
}

/** Settings in a [file], read anew each time because the app and its widget are two programs. */
class SharedPreferences(
    private val file: File,
) {
    val all: Map<String, Any?> get() = read().let { json -> json.keys().asSequence().associateWith(json::opt) }

    private fun read(): JSONObject =
        try {
            if (file.exists()) JSONObject(file.readText()) else JSONObject()
        } catch (_: IOException) {
            JSONObject()
        }

    private fun <T> get(
        key: String,
        fallback: T,
        read: JSONObject.() -> T,
    ): T = read().let { if (it.isNull(key)) fallback else it.read() }

    fun contains(key: String): Boolean = !read().isNull(key)

    fun getString(
        key: String,
        fallback: String?,
    ): String? = get(key, fallback) { getString(key) }

    fun getBoolean(
        key: String,
        fallback: Boolean,
    ): Boolean = get(key, fallback) { getBoolean(key) }

    fun getInt(
        key: String,
        fallback: Int,
    ): Int = get(key, fallback) { getInt(key) }

    fun getLong(
        key: String,
        fallback: Long,
    ): Long = get(key, fallback) { getLong(key) }

    fun edit() = Editor()

    inner class Editor {
        private val changes = mutableMapOf<String, Any?>()

        private fun change(
            key: String,
            value: Any?,
        ) = apply { changes[key] = value }

        fun putString(
            key: String,
            value: String?,
        ) = change(key, value)

        fun putBoolean(
            key: String,
            value: Boolean,
        ) = change(key, value)

        fun putInt(
            key: String,
            value: Int,
        ) = change(key, value)

        fun putLong(
            key: String,
            value: Long,
        ) = change(key, value)

        fun remove(key: String) = change(key, null)

        fun apply() {
            val json = read()
            changes.forEach { (key, value) -> json.put(key, value) }
            file.writeText(json.toString())
        }
    }
}

/** [pattern] with the [values] in place of "%1$s", "%d", "%.2f" and the like. */
internal fun fillIn(
    pattern: String,
    values: Array<out Any?>,
): String {
    var next = 0
    return PLACE.replace(pattern) { found ->
        val (position, digits, kind) = found.destructured
        if (kind == "%") return@replace "%"
        val value = values[position.toIntOrNull()?.minus(1) ?: next++]
        if (kind == "f") (value as Double).withDigits(digits.toInt()) else value.toString()
    }
}

private val PLACE = Regex("""%(?:(\d+)\$)?(?:\.(\d+))?([sdf%])""")

private fun Double.withDigits(count: Int): String {
    var scale = 1L
    repeat(count) { scale *= 10 }
    val scaled = kotlin.math.round(kotlin.math.abs(this) * scale).toLong()
    val sign = if (this < 0 && scaled != 0L) "-" else ""
    return "$sign${scaled / scale}.${(scaled % scale).toString().padStart(count, '0')}"
}
