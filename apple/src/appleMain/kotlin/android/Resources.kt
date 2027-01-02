@file:Suppress("PackageDirectoryMismatch")

package android.content.res

import android.graphics.drawable.Drawable
import android.graphics.drawable.PictureReader
import android.view.animation.Animation
import org.w3c.dom.Element
import org.w3c.dom.parseXml
import vu.linh.weather.RESOURCE_NAMES
import java.io.File
import java.io.InputStream

/** The Android app's own resources in [folder], as they are in its source code. */
class Resources(
    private val folder: File,
    density: Float,
    isNight: Boolean,
) {
    val displayMetrics = DisplayMetrics(density)
    val configuration = Configuration(isNight)

    /** By type and name, such as "color/widget_text". */
    private val values: Map<String, Element> by lazy {
        listOf("strings", "brand", "icon_packs", "styles")
            .map { read("values/$it") }
            .flatMap(Element::children)
            .associateBy {
                it.tagName.replace("string-array", "array") + "/" + it.getAttribute("name").replace('.', '_')
            }
    }
    private val layouts = mutableMapOf<String, Element>()

    private fun nameOf(id: Int) = RESOURCE_NAMES[id - 1]

    private fun valueOf(id: Int): String = values.getValue(nameOf(id)).textContent

    fun textOf(id: Int): String = plain(valueOf(id))

    /**
     * As Android reads a text: spaces in a row count as one, and a backslash keeps what follows as it is, or begins the
     * number of a character.
     */
    private fun plain(text: String) =
        text
            .trim()
            .replace(SPACES, " ")
            .replace(ESCAPED) { found ->
                val number = found.groupValues[2]
                if (number.isEmpty()) found.groupValues[1] else number.toInt(16).toChar().toString()
            }

    fun getStringArray(id: Int): Array<String> =
        values
            .getValue(nameOf(id))
            .children
            .map { plain(it.textContent) }
            .toTypedArray()

    fun colorOf(id: Int): Int = colorOf(valueOf(id))

    /** From "#RRGGBB", "#AARRGGBB" or "@color/name". */
    fun colorOf(text: String): Int {
        if (text.startsWith("@")) return colorOf(values.getValue(text.drop(1)).textContent)
        val digits = text.removePrefix("#")
        return (if (digits.length == 6) "FF$digits" else digits).toLong(16).toInt()
    }

    /** From "16dp", "16sp" or "@dimen/name", in dp. */
    fun sizeOf(text: String): Float =
        if (text.startsWith("@")) {
            sizeOf(values.getValue(text.drop(1)).textContent)
        } else {
            text.trimEnd { it.isLetter() }.toFloat()
        }

    /** Null for one that isn't there. */
    fun drawableOf(id: Int): Drawable? = if (id == 0) null else drawableOf(nameOf(id).substringAfter('/'))

    fun drawableOf(name: String): Drawable = PictureReader(folder, this).read(name)

    internal fun layoutOf(id: Int): Element {
        val name = nameOf(id).substringAfter('/')
        return layouts.getOrPut(name) { read("layout/$name") }
    }

    internal fun animationOf(name: String) = Animation(read(name), this)

    internal fun interpolatorOf(name: String): Element = read(name)

    fun openRawResource(id: Int) = InputStream(File(folder, "${nameOf(id)}.txt"))

    /** From "@anim/name" or "anim/name". */
    private fun read(name: String): Element = parseXml(File(folder, "${name.removePrefix("@")}.xml"))

    /** With the attributes of its style and of what that builds on, where [element] has none of its own. */
    internal fun attributesOf(element: Element): Map<String, String> {
        val style = element.attributes["style"] ?: return element.attributes
        return styleOf(style.substringAfter("@style/")) + element.attributes
    }

    internal fun attributesOfStyle(id: Int) = styleOf(nameOf(id).substringAfter("/"))

    private fun styleOf(name: String): Map<String, String> {
        val style = values["style/" + name.replace('.', '_')] ?: return emptyMap()
        val parent = style.attributes["parent"] ?: name.substringBeforeLast('.', "")
        return styleOf(parent.substringAfter("@style/")) +
            style.children.associate { it.getAttribute("name") to it.textContent }
    }

    fun obtainTypedArray(id: Int) =
        TypedArray(values.getValue(nameOf(id)).children.map { numberOf(it.textContent.trim()) })

    /** Of a resource named as "@drawable/name", and 0 for "@null". */
    fun numberOf(text: String): Int = numbers[text.removePrefix("@").removePrefix("+")] ?: 0

    fun getResourceTypeName(id: Int): String = nameOf(id).substringBefore('/')

    private companion object {
        val ESCAPED = Regex("""\\(u([0-9A-Fa-f]{4})|.)""")
        val SPACES = Regex("\\s+")
        val numbers by lazy { RESOURCE_NAMES.withIndex().associate { (index, name) -> name to index + 1 } }
    }
}

class DisplayMetrics(
    /** How many pixels a dp has. */
    val density: Float,
)

class Configuration(
    val isNightModeActive: Boolean,
)

class TypedArray(
    private val numbers: List<Int>,
) {
    fun length() = numbers.size

    fun getResourceId(
        index: Int,
        fallback: Int,
    ) = numbers[index].takeIf { it != 0 } ?: fallback

    fun recycle() = Unit
}

class ColorStateList private constructor(
    val color: Int,
) {
    companion object {
        fun valueOf(color: Int) = ColorStateList(color)
    }
}
