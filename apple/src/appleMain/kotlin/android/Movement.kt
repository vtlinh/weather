@file:Suppress("PackageDirectoryMismatch")

package android.view.animation

import android.content.res.Resources
import org.w3c.dom.Element
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * How something stands at a moment. A point goes from (x, y) to (a·x + c·y + [x], b·x + d·y + [y]), counted from the top left
 * corner of what moves.
 */
class Pose(
    val a: Double = 1.0,
    val b: Double = 0.0,
    val c: Double = 0.0,
    val d: Double = 1.0,
    val x: Double = 0.0,
    val y: Double = 0.0,
    val opacity: Double = 1.0,
) {
    /** What stands like [other] first, and then like this. */
    internal operator fun times(other: Pose) =
        Pose(
            a * other.a + c * other.b,
            b * other.a + d * other.b,
            a * other.c + c * other.d,
            b * other.c + d * other.d,
            a * other.x + c * other.y + x,
            b * other.x + d * other.y + y,
            opacity * other.opacity,
        )

    /** The same, with one of its lengths for [size] of those here. */
    internal fun per(size: Double) = Pose(a, b, c, d, x / size, y / size, opacity)

    internal companion object {
        fun turned(
            degrees: Double,
            x: Double,
            y: Double,
        ): Pose {
            val angle = degrees * PI / 180
            val turn = Pose(cos(angle), sin(angle), -sin(angle), cos(angle))
            return Pose(x = x, y = y) * turn * Pose(x = -x, y = -y)
        }
    }
}

/** What moves again and again: how it stands, at moments that are equally far apart from the first to the last. */
class Movement internal constructor(
    val seconds: Double,
    val poses: List<Pose>,
) {
    internal constructor(seconds: Double, poseAt: (share: Double) -> Pose) :
        this(
            seconds,
            (seconds * PER_SECOND).toInt().coerceIn(2, MOST).let { last ->
                // The end itself would be the beginning of the next round.
                List(last + 1) { poseAt(if (it == last) 0.9999 else it.toDouble() / last) }
            },
        )

    private companion object {
        const val PER_SECOND = 60
        const val MOST = 600
    }
}

/** One of the Android app's animations, whose [root] is one movement or a set of them. */
internal class Animation(
    private val root: Element,
    private val resources: Resources,
) {
    private val parts = if (root.tagName == "set") root.children else listOf(root)
    private val end = parts.maxOf { it.number("startOffset") + it.number("duration") }

    /** After [time] in milliseconds, of something this [width] and [height]. */
    fun poseAt(
        time: Double,
        width: Float,
        height: Float,
    ): Pose {
        if (time > end && root.android("fillAfter") != "true") return Pose()
        return parts.fold(Pose()) { pose, part ->
            val done = shareOf(part, time) ?: return@fold pose
            pose * part.poseAt(done, width, height)
        }
    }

    /** How much of the [part] is over, or null while it does nothing. */
    private fun shareOf(
        part: Element,
        time: Double,
    ): Double? {
        val done = (time - part.number("startOffset")) / part.number("duration")
        if (part.android("fillEnabled") == "true") {
            if (done >= 1 || (done < 0 && part.android("fillBefore") == "false")) return null
        }
        val isShared = root.android("shareInterpolator") != "false"
        val curve = (if (isShared) root else part).android("interpolator")
        return curved(done.coerceIn(0.0, 1.0), curve)
    }

    private fun curved(
        share: Double,
        curve: String,
    ): Double =
        when {
            curve.isEmpty() -> cos((share + 1) * PI) / 2 + 0.5
            curve == "@android:anim/linear_interpolator" -> share
            curve == "@android:anim/cycle_interpolator" -> sin(2 * PI * share)
            else -> sin(2 * PI * resources.interpolatorOf(curve).number("cycles") * share)
        }

    private fun Element.poseAt(
        done: Double,
        width: Float,
        height: Float,
    ): Pose {
        fun between(
            from: String,
            to: String,
            size: Float = 1f,
        ) = lengthOf(from, size).let { it + (lengthOf(to, size) - it) * done }
        val pivotX = lengthOf("pivotX", width)
        val pivotY = lengthOf("pivotY", height)
        return when (tagName) {
            "alpha" -> {
                Pose(opacity = between("fromAlpha", "toAlpha").coerceIn(0.0, 1.0))
            }

            "translate" -> {
                Pose(x = between("fromXDelta", "toXDelta", width), y = between("fromYDelta", "toYDelta", height))
            }

            "rotate" -> {
                Pose.turned(between("fromDegrees", "toDegrees"), pivotX, pivotY)
            }

            "scale" -> {
                val scale = Pose(a = between("fromXScale", "toXScale"), d = between("fromYScale", "toYScale"))
                Pose(x = pivotX, y = pivotY) * scale * Pose(x = -pivotX, y = -pivotY)
            }

            else -> {
                error("Movements of the kind $tagName aren't known here")
            }
        }
    }
}

private fun Element.android(name: String): String = getAttribute("android:$name")

private fun Element.number(name: String): Double = android(name).toDoubleOrNull() ?: 0.0

/** From "8%" of this [size], or a plain number. */
internal fun Element.lengthOf(
    name: String,
    size: Float,
): Double {
    val text = android(name)
    return if (text.endsWith("%")) text.dropLast(1).toDouble() / 100 * size else number(name)
}
