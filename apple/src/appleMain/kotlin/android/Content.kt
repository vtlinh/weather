// What the shared code asks Android for: texts and colors, the settings, and where to keep files.
@file:Suppress("PackageDirectoryMismatch")

package android.content

import android.content.res.Resources
import android.graphics.drawable.Drawable
import java.io.File
import java.io.IOException

/**
 * Where the app keeps what it knows ([folder]), and how the device is set up. The app and its widget share the folder,
 * so nothing of it is held in memory.
 */
class Context(
    val folder: File,
    val resources: Resources,
    /** Whether what the person wants to move may do so. */
    val mayMove: Boolean = false,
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
    ) = SharedPreferences(File(folder, name))

    companion object {
        const val MODE_PRIVATE = 0
    }
}

/**
 * Settings, each in a file of its own in this [folder]. So the app and its widget, which are two programs, never undo each
 * other's changes, and reading one of them doesn't read the forecasts too.
 */
class SharedPreferences(
    private val folder: File,
) {
    val all: Map<String, String?>
        get() = folder.listFiles { true }.orEmpty().associate { it.name to getString(it.name, null) }

    fun contains(key: String): Boolean = File(folder, key).exists()

    fun getString(
        key: String,
        fallback: String?,
    ): String? =
        try {
            File(folder, key).readText()
        } catch (_: IOException) {
            fallback
        }

    fun getBoolean(
        key: String,
        fallback: Boolean,
    ): Boolean = getString(key, null)?.toBooleanStrictOrNull() ?: fallback

    fun getInt(
        key: String,
        fallback: Int,
    ): Int = getString(key, null)?.toIntOrNull() ?: fallback

    fun getLong(
        key: String,
        fallback: Long,
    ): Long = getString(key, null)?.toLongOrNull() ?: fallback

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
            folder.mkdirs()
            for ((key, value) in changes) {
                val file = File(folder, key)
                if (value == null) file.delete() else file.writeText(value.toString())
            }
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
    val digits = if (count == 0) "" else ".${(scaled % scale).toString().padStart(count, '0')}"
    return "$sign${scaled / scale}$digits"
}
