@file:Suppress("PackageDirectoryMismatch")

package android.animation

import kotlin.math.pow

/** Mixes two colors as light mixes. */
class ArgbEvaluator {
    fun evaluate(
        share: Float,
        from: Any,
        to: Any,
    ): Any {
        fun mixed(shift: Int): Int {
            val gamma = if (shift == 24) 1.0 else 2.2

            fun part(color: Any) = ((color as Int ushr shift and 0xFF) / 255.0).pow(gamma)
            val value = part(from) + share * (part(to) - part(from))
            return (value.pow(1 / gamma) * 255 + 0.5).toInt() shl shift
        }
        return listOf(24, 16, 8, 0).fold(0) { all, shift -> all or mixed(shift) }
    }
}
