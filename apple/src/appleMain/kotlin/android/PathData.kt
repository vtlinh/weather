@file:Suppress("PackageDirectoryMismatch")

package android.graphics.drawable

import android.graphics.Path
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

private val COMMAND = Regex("([a-zA-Z])([^a-zA-Z]*)")

/** How many numbers follow each command, over and over. */
private val COUNTS = mapOf('M' to 2, 'L' to 2, 'H' to 1, 'V' to 1, 'C' to 6, 'S' to 4, 'Q' to 4, 'A' to 7)

/** The path that [data] describes in the language of SVG pictures. */
internal fun pathOf(data: String): Path {
    val path = Path()
    var x = 0.0
    var y = 0.0
    var startX = 0.0
    var startY = 0.0

    // The last handle of a curve, which the next one can mirror.
    var handleX = 0.0
    var handleY = 0.0

    fun curveTo(
        x1: Double,
        y1: Double,
        x2: Double,
        y2: Double,
        toX: Double,
        toY: Double,
    ) = path.cubicTo(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat(), toX.toFloat(), toY.toFloat())

    for (found in COMMAND.findAll(data)) {
        val letter = found.groupValues[1].single()
        val command = letter.uppercaseChar()
        if (command == 'Z') {
            path.close()
            x = startX
            y = startY
            continue
        }
        val count = COUNTS[command] ?: error("The command $letter isn't known here")
        val numbers = numbersIn(found.groupValues[2], isArc = command == 'A')
        for ((index, n) in numbers.chunked(count).withIndex()) {
            val fromX = if (letter.isLowerCase()) x else 0.0
            val fromY = if (letter.isLowerCase()) y else 0.0
            val toX = if (command == 'V') x else fromX + n[if (command == 'H') 0 else count - 2]
            val toY = if (command == 'H') y else fromY + n[count - 1]
            var nextHandleX = toX
            var nextHandleY = toY
            when (command) {
                'M' -> {
                    // More points after the first are lines.
                    if (index == 0) {
                        path.moveTo(toX.toFloat(), toY.toFloat())
                        startX = toX
                        startY = toY
                    } else {
                        path.lineTo(toX.toFloat(), toY.toFloat())
                    }
                }

                'L', 'H', 'V' -> {
                    path.lineTo(toX.toFloat(), toY.toFloat())
                }

                'C' -> {
                    nextHandleX = fromX + n[2]
                    nextHandleY = fromY + n[3]
                    curveTo(fromX + n[0], fromY + n[1], nextHandleX, nextHandleY, toX, toY)
                }

                'S' -> {
                    nextHandleX = fromX + n[0]
                    nextHandleY = fromY + n[1]
                    curveTo(2 * x - handleX, 2 * y - handleY, nextHandleX, nextHandleY, toX, toY)
                }

                'Q' -> {
                    val middleX = fromX + n[0]
                    val middleY = fromY + n[1]
                    curveTo(
                        x + (middleX - x) * 2 / 3,
                        y + (middleY - y) * 2 / 3,
                        toX + (middleX - toX) * 2 / 3,
                        toY + (middleY - toY) * 2 / 3,
                        toX,
                        toY,
                    )
                }

                'A' -> {
                    path.arcBetween(x, y, toX, toY, n)
                }
            }
            x = toX
            y = toY
            handleX = nextHandleX
            handleY = nextHandleY
        }
    }
    return path
}

/** Numbers can stand without anything between them, as in "1-2" and ".5.5", and so can the two flags of an arc. */
private fun numbersIn(
    text: String,
    isArc: Boolean,
): List<Double> {
    val numbers = mutableListOf<Double>()
    var at = 0
    while (true) {
        while (at < text.length && (text[at].isWhitespace() || text[at] == ',')) at++
        if (at == text.length) return numbers
        val start = at
        if (isArc && numbers.size % 7 in 3..4) {
            at++
        } else {
            if (text[at] in "+-") at++
            var hasPoint = false
            while (at < text.length && (text[at].isDigit() || (text[at] == '.' && !hasPoint))) {
                if (text[at] == '.') hasPoint = true
                at++
            }
        }
        numbers += text.substring(start, at).toDouble()
    }
}

/** As the SVG standard says, under "Conversion from endpoint to center parameterization". */
private fun Path.arcBetween(
    x: Double,
    y: Double,
    toX: Double,
    toY: Double,
    numbers: List<Double>,
) {
    var radiusX = abs(numbers[0])
    var radiusY = abs(numbers[1])
    if (radiusX == 0.0 || radiusY == 0.0) return lineTo(toX.toFloat(), toY.toFloat())
    if (x == toX && y == toY) return
    val turn = numbers[2] * PI / 180
    val isLarge = numbers[3] != 0.0
    val isClockwise = numbers[4] != 0.0
    val halfX = (cos(turn) * (x - toX) + sin(turn) * (y - toY)) / 2
    val halfY = (-sin(turn) * (x - toX) + cos(turn) * (y - toY)) / 2
    // One too small to reach both points grows until it does.
    val stretch = hypot(halfX / radiusX, halfY / radiusY)
    if (stretch > 1) {
        radiusX *= stretch
        radiusY *= stretch
    }
    val a = radiusX * radiusX
    val b = radiusY * radiusY
    val below = a * halfY * halfY + b * halfX * halfX
    val share = sqrt(maxOf(0.0, (a * b - below) / below)) * if (isLarge == isClockwise) -1 else 1
    val midX = share * radiusX * halfY / radiusY
    val midY = -share * radiusY * halfX / radiusX
    val start = atan2((halfY - midY) / radiusY, (halfX - midX) / radiusX)
    var sweep = atan2((-halfY - midY) / radiusY, (-halfX - midX) / radiusX) - start
    if (isClockwise && sweep < 0) sweep += 2 * PI
    if (!isClockwise && sweep > 0) sweep -= 2 * PI
    addArc(
        cos(turn) * midX - sin(turn) * midY + (x + toX) / 2,
        sin(turn) * midX + cos(turn) * midY + (y + toY) / 2,
        radiusX,
        radiusY,
        turn,
        start,
        sweep,
    )
}
