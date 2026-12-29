@file:Suppress("PackageDirectoryMismatch")

package android.view

object View {
    const val VISIBLE = 0
    const val GONE = 8
}

/** With Android's own numbers, which code combines. */
object Gravity {
    const val CENTER_HORIZONTAL = 0x01
    const val LEFT = 0x03
    const val RIGHT = 0x05
    const val CENTER_VERTICAL = 0x10
    const val TOP = 0x30
    const val BOTTOM = 0x50
    const val START = LEFT
    const val END = RIGHT
    const val CENTER = CENTER_HORIZONTAL or CENTER_VERTICAL
    private const val HORIZONTAL = 0x07
    private const val VERTICAL = 0x70

    /** From a layout's "end|center_vertical". */
    internal fun of(text: String?): Int =
        text.orEmpty().split('|').fold(0) { all, word ->
            all or
                when (word) {
                    "center" -> CENTER
                    "center_horizontal" -> CENTER_HORIZONTAL
                    "center_vertical" -> CENTER_VERTICAL
                    "end", "right" -> RIGHT
                    "start", "left" -> LEFT
                    "top" -> TOP
                    "bottom" -> BOTTOM
                    else -> 0
                }
        }

    /** How much of the [room] that is left over goes before what has this [gravity], from side to side. */
    internal fun before(
        gravity: Int,
        room: Float,
    ): Float = room * share(gravity and HORIZONTAL, CENTER_HORIZONTAL, RIGHT)

    /** As [before], from top to bottom. */
    internal fun above(
        gravity: Int,
        room: Float,
    ): Float = room * share(gravity and VERTICAL, CENTER_VERTICAL, BOTTOM)

    private fun share(
        gravity: Int,
        center: Int,
        end: Int,
    ) = when (gravity) {
        center -> 0.5f
        end -> 1f
        else -> 0f
    }
}
