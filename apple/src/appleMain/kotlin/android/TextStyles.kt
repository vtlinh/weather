@file:Suppress("PackageDirectoryMismatch", "UNUSED_PARAMETER")

package android.text.style

import android.content.Context

class RelativeSizeSpan(
    val scale: Float,
)

class TypefaceSpan(
    val family: String,
)

/** Of the styles, only the shadows of WidgetLook are used here, for a text on a dark or a light background. */
class TextAppearanceSpan(
    context: Context,
    style: Int,
) {
    val shadowColor: Int
    val shadowRadius: Float

    init {
        val attributes = context.resources.attributesOfStyle(style)
        shadowColor = context.resources.colorOf(attributes.getValue("android:shadowColor"))
        shadowRadius = attributes.getValue("android:shadowRadius").toFloat()
    }
}
