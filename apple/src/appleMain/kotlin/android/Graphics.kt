// Android's drawing, on top of Apple's Core Graphics. As on Android, y grows downward and sizes are in pixels.
@file:Suppress("PackageDirectoryMismatch")

package android.graphics

import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.cValue
import kotlinx.cinterop.get
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGAffineTransformConcat
import platform.CoreGraphics.CGAffineTransformInvert
import platform.CoreGraphics.CGAffineTransformMakeTranslation
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGBitmapContextGetBytesPerRow
import platform.CoreGraphics.CGBitmapContextGetData
import platform.CoreGraphics.CGBlendMode
import platform.CoreGraphics.CGColorCreate
import platform.CoreGraphics.CGColorRelease
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGContextAddPath
import platform.CoreGraphics.CGContextBeginTransparencyLayer
import platform.CoreGraphics.CGContextClip
import platform.CoreGraphics.CGContextClipToRect
import platform.CoreGraphics.CGContextConcatCTM
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextDrawLinearGradient
import platform.CoreGraphics.CGContextDrawRadialGradient
import platform.CoreGraphics.CGContextEOFillPath
import platform.CoreGraphics.CGContextEndTransparencyLayer
import platform.CoreGraphics.CGContextFillPath
import platform.CoreGraphics.CGContextFillRect
import platform.CoreGraphics.CGContextGetCTM
import platform.CoreGraphics.CGContextGetClipBoundingBox
import platform.CoreGraphics.CGContextRef
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextReplacePathWithStrokedPath
import platform.CoreGraphics.CGContextRestoreGState
import platform.CoreGraphics.CGContextRotateCTM
import platform.CoreGraphics.CGContextSaveGState
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextSetAlpha
import platform.CoreGraphics.CGContextSetBlendMode
import platform.CoreGraphics.CGContextSetInterpolationQuality
import platform.CoreGraphics.CGContextSetLineCap
import platform.CoreGraphics.CGContextSetLineJoin
import platform.CoreGraphics.CGContextSetLineWidth
import platform.CoreGraphics.CGContextSetRGBFillColor
import platform.CoreGraphics.CGContextSetRGBStrokeColor
import platform.CoreGraphics.CGContextSetShadowWithColor
import platform.CoreGraphics.CGContextStrokePath
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGGradientCreateWithColorComponents
import platform.CoreGraphics.CGGradientRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGLineCap
import platform.CoreGraphics.CGLineJoin
import platform.CoreGraphics.CGPathAddCurveToPoint
import platform.CoreGraphics.CGPathAddLineToPoint
import platform.CoreGraphics.CGPathAddPath
import platform.CoreGraphics.CGPathAddRect
import platform.CoreGraphics.CGPathCloseSubpath
import platform.CoreGraphics.CGPathCreateMutable
import platform.CoreGraphics.CGPathIsEmpty
import platform.CoreGraphics.CGPathMoveToPoint
import platform.CoreGraphics.CGPathRelease
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.CoreGraphics.kCGGradientDrawsAfterEndLocation
import platform.CoreGraphics.kCGGradientDrawsBeforeStartLocation
import platform.CoreGraphics.kCGInterpolationHigh
import platform.CoreGraphics.kCGInterpolationNone
import kotlin.experimental.ExperimentalNativeApi
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan
import kotlin.native.ref.createCleaner

private val colors by lazy { CGColorSpaceCreateWithName(kCGColorSpaceSRGB) }

private fun part(
    color: Int,
    shift: Int,
): Double = (color ushr shift and 0xFF) / 255.0

object Color {
    const val TRANSPARENT = 0
    const val BLACK = 0xFF000000.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()

    fun alpha(color: Int): Int = color ushr 24

    fun argb(
        alpha: Float,
        red: Float,
        green: Float,
        blue: Float,
    ): Int = listOf(alpha, red, green, blue).fold(0) { all, part -> all shl 8 or (part * 255 + 0.5f).toInt() }

    /** How bright it looks, from 0 to 1. */
    fun luminance(color: Int): Float =
        listOf(16 to 0.2126, 8 to 0.7152, 0 to 0.0722)
            .sumOf { (shift, weight) ->
                val value = part(color, shift)
                weight * if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
            }.toFloat()
}

class PointF(
    val x: Float,
    val y: Float,
)

class RectF(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width get() = right - left
    val height get() = bottom - top
}

enum class BlendMode(
    internal val value: CGBlendMode,
) {
    SRC_OVER(CGBlendMode.kCGBlendModeNormal),
    DST_IN(CGBlendMode.kCGBlendModeDestinationIn),
    DST_OUT(CGBlendMode.kCGBlendModeDestinationOut),
}

object Shader {
    enum class TileMode { CLAMP }
}

/** A change of color, which goes on with its first and last one at both ends. */
abstract class Gradient internal constructor(
    private val colorsInOrder: IntArray,
    private val positions: FloatArray,
) {
    internal abstract fun draw(
        context: CGContextRef,
        gradient: platform.CoreGraphics.CGGradientRef,
    )

    internal fun fill(context: CGContextRef) {
        val parts =
            colorsInOrder.flatMap { color -> listOf(16, 8, 0, 24).map { part(color, it) } }.toDoubleArray()
        val gradient =
            CGGradientCreateWithColorComponents(
                colors,
                kotlinx.cinterop.cValuesOf(*parts),
                kotlinx.cinterop.cValuesOf(*positions.map(Float::toDouble).toDoubleArray()),
                positions.size.toULong(),
            ) ?: return
        draw(context, gradient)
        CGGradientRelease(gradient)
    }

    internal companion object {
        val ON_BOTH_SIDES = kCGGradientDrawsBeforeStartLocation or kCGGradientDrawsAfterEndLocation
    }
}

@Suppress("UNUSED_PARAMETER")
class LinearGradient(
    private val x: Float,
    private val y: Float,
    private val endX: Float,
    private val endY: Float,
    colors: IntArray,
    positions: FloatArray,
    mode: Shader.TileMode,
) : Gradient(colors, positions) {
    override fun draw(
        context: CGContextRef,
        gradient: platform.CoreGraphics.CGGradientRef,
    ) = CGContextDrawLinearGradient(
        context,
        gradient,
        CGPointMake(x.toDouble(), y.toDouble()),
        CGPointMake(endX.toDouble(), endY.toDouble()),
        ON_BOTH_SIDES,
    )
}

internal class RadialGradient(
    private val x: Float,
    private val y: Float,
    private val radius: Float,
    colors: IntArray,
    positions: FloatArray,
) : Gradient(colors, positions) {
    override fun draw(
        context: CGContextRef,
        gradient: platform.CoreGraphics.CGGradientRef,
    ) {
        val center = CGPointMake(x.toDouble(), y.toDouble())
        CGContextDrawRadialGradient(context, gradient, center, 0.0, center, radius.toDouble(), ON_BOTH_SIDES)
    }
}

/** Blurs what is drawn as far as Android does for this [radius]. */
@Suppress("UNUSED_PARAMETER")
class BlurMaskFilter(
    radius: Float,
    blur: Blur,
) {
    enum class Blur { NORMAL }

    internal val spread = radius * 0.57735f + 0.5f
}

class Matrix {
    internal var scaleX = 1f
    internal var scaleY = 1f
    internal var moveX = 0f
    internal var moveY = 0f

    fun setScale(
        x: Float,
        y: Float,
        aroundX: Float,
        aroundY: Float,
    ) {
        scaleX = x
        scaleY = y
        moveX = aroundX - aroundX * x
        moveY = aroundY - aroundY * y
    }
}

@OptIn(ExperimentalNativeApi::class)
class Path {
    enum class FillType {
        WINDING,
        EVEN_ODD,

        /** Everything that isn't inside. */
        INVERSE_WINDING,
    }

    var fillType = FillType.WINDING
    internal var value = checkNotNull(CGPathCreateMutable())
        private set

    @Suppress("unused")
    private var cleaner = createCleaner(value) { CGPathRelease(it) }

    fun moveTo(
        x: Float,
        y: Float,
    ) = CGPathMoveToPoint(value, null, x.toDouble(), y.toDouble())

    fun lineTo(
        x: Float,
        y: Float,
    ) = CGPathAddLineToPoint(value, null, x.toDouble(), y.toDouble())

    fun cubicTo(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        x: Float,
        y: Float,
    ) = CGPathAddCurveToPoint(
        value,
        null,
        x1.toDouble(),
        y1.toDouble(),
        x2.toDouble(),
        y2.toDouble(),
        x.toDouble(),
        y.toDouble(),
    )

    fun close() = CGPathCloseSubpath(value)

    /** Along the ellipse in [oval], from [start] on for [sweep] degrees, clockwise. */
    fun arcTo(
        oval: RectF,
        start: Float,
        sweep: Float,
    ) {
        val centerX = (oval.left + oval.right) / 2.0
        val centerY = (oval.top + oval.bottom) / 2.0
        val from = start * PI / 180
        val x = centerX + oval.width / 2 * cos(from)
        val y = centerY + oval.height / 2 * sin(from)
        if (CGPathIsEmpty(value)) moveTo(x.toFloat(), y.toFloat()) else lineTo(x.toFloat(), y.toFloat())
        addArc(centerX, centerY, oval.width / 2.0, oval.height / 2.0, turn = 0.0, from, sweep * PI / 180)
    }

    /** From where the path is, along an ellipse that is turned by [turn]. All angles are in radians. */
    internal fun addArc(
        centerX: Double,
        centerY: Double,
        radiusX: Double,
        radiusY: Double,
        turn: Double,
        start: Double,
        sweep: Double,
    ) {
        val count = max(1, ceil(abs(sweep) / (PI / 2) - 1e-6).toInt())
        val step = sweep / count
        // How far the handles of a curve reach that comes this close to a circle.
        val reach = 4.0 / 3 * tan(step / 4)

        fun point(
            x: Double,
            y: Double,
        ) = Pair(
            (centerX + radiusX * x * cos(turn) - radiusY * y * sin(turn)).toFloat(),
            (centerY + radiusX * x * sin(turn) + radiusY * y * cos(turn)).toFloat(),
        )
        repeat(count) {
            val a = start + it * step
            val b = a + step
            val (x1, y1) = point(cos(a) - reach * sin(a), sin(a) + reach * cos(a))
            val (x2, y2) = point(cos(b) + reach * sin(b), sin(b) - reach * cos(b))
            val (x, y) = point(cos(b), sin(b))
            cubicTo(x1, y1, x2, y2, x, y)
        }
    }

    internal fun addOval(oval: RectF) {
        arcTo(oval, 0f, 360f)
        close()
    }

    internal fun addRoundRect(
        rect: RectF,
        radius: Float,
    ) {
        val size = 2 * minOf(radius, rect.width / 2, rect.height / 2)

        fun corner(
            left: Float,
            top: Float,
            start: Float,
        ) = arcTo(RectF(left, top, left + size, top + size), start, 90f)
        corner(rect.left, rect.top, 180f)
        corner(rect.right - size, rect.top, 270f)
        corner(rect.right - size, rect.bottom - size, 0f)
        corner(rect.left, rect.bottom - size, 90f)
        close()
    }

    fun transform(matrix: Matrix) {
        val old = value
        val oldCleaner = cleaner
        value = checkNotNull(CGPathCreateMutable())
        cleaner = createCleaner(value) { CGPathRelease(it) }
        val change =
            cValue<platform.CoreGraphics.CGAffineTransform> {
                a = matrix.scaleX.toDouble()
                d = matrix.scaleY.toDouble()
                tx = matrix.moveX.toDouble()
                ty = matrix.moveY.toDouble()
            }
        CGPathAddPath(value, change, old)
        // Not before here.
        oldCleaner.hashCode()
    }
}

class Paint(
    @Suppress("UNUSED_PARAMETER") flags: Int = 0,
) {
    enum class Style { FILL, STROKE }

    enum class Join(
        internal val value: CGLineJoin,
    ) {
        MITER(CGLineJoin.kCGLineJoinMiter),
        ROUND(CGLineJoin.kCGLineJoinRound),
    }

    internal var strokeCap = CGLineCap.kCGLineCapButt
    var style = Style.FILL
    var strokeWidth = 0f
    var strokeJoin = Join.MITER
    var color = Color.BLACK
    var alpha: Int
        get() = Color.alpha(color)
        set(value) {
            color = color and 0xFFFFFF or (value shl 24)
        }
    var shader: Gradient? = null
    var maskFilter: BlurMaskFilter? = null
    var blendMode = BlendMode.SRC_OVER
    var typeface = Typeface.DEFAULT
    var textSize = 12f

    class FontMetrics(
        /** Below zero. */
        val ascent: Float,
        val descent: Float,
    )

    val fontMetrics: FontMetrics
        get() = TextLine("0", textSize, typeface).run { FontMetrics(-ascent, descent) }

    fun measureText(text: String): Float = TextLine(text, textSize, typeface).width

    companion object {
        /** Everything is drawn with smooth edges here. */
        const val ANTI_ALIAS_FLAG = 1
    }
}

@OptIn(ExperimentalNativeApi::class)
class Bitmap private constructor(
    val width: Int,
    val height: Int,
    private val isMask: Boolean = false,
) {
    enum class Config {
        ARGB_8888,
        ALPHA_8,
    }

    /** How many of its pixels make up an inch. */
    var density = SHARP

    internal val context =
        checkNotNull(
            CGBitmapContextCreate(
                null,
                width.toULong(),
                height.toULong(),
                8u,
                0u,
                colors,
                CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value or kCGBitmapByteOrder32Little,
            ),
        ).also {
            CGContextTranslateCTM(it, 0.0, height.toDouble())
            CGContextScaleCTM(it, 1.0, -1.0)
            CGContextSetInterpolationQuality(it, kCGInterpolationHigh)
        }

    @Suppress("unused")
    private val cleaner = createCleaner(context) { CGContextRelease(it) }

    private val pixels: CPointer<UIntVar> get() = checkNotNull(CGBitmapContextGetData(context)).reinterpret()
    private val perRow = (CGBitmapContextGetBytesPerRow(context) / 4u).toInt()

    internal fun <T> withImage(use: (CGImageRef) -> T): T {
        val image = checkNotNull(CGBitmapContextCreateImage(context))
        return use(image).also { CGImageRelease(image) }
    }

    fun getPixel(
        x: Int,
        y: Int,
    ): Int {
        val pixel = pixels[y * perRow + x].toInt()
        val alpha = Color.alpha(pixel)
        if (alpha == 0) return 0
        // They are stored as they look on black.
        return listOf(16, 8, 0).fold(alpha) { all, shift ->
            all shl 8 or minOf(255, ((pixel ushr shift and 0xFF) * 255 + alpha / 2) / alpha)
        }
    }

    fun setPixel(
        x: Int,
        y: Int,
        color: Int,
    ) {
        val alpha = Color.alpha(color)
        val pixel =
            listOf(
                16,
                8,
                0,
            ).fold(alpha) { all, shift -> all shl 8 or (color ushr shift and 0xFF) * alpha / 255 }
        pixels[y * perRow + x] = pixel.toUInt()
    }

    /** What is there, blurred as [paint] says, whatever its color. [corner] gets where its corner belongs. */
    fun extractAlpha(
        paint: Paint,
        corner: IntArray,
    ): Bitmap {
        val room = ceil(3 * (paint.maskFilter?.spread ?: 0f)).toInt()
        corner[0] = -room
        corner[1] = -room
        val mask = Bitmap(width + 2 * room, height + 2 * room, isMask = true)
        val canvas = Canvas(mask)
        canvas.translate(room.toFloat(), room.toFloat())
        canvas.blurred(paint.maskFilter, Color.BLACK) { canvas.drawBitmap(this, 0f, 0f, null) }
        return mask
    }

    fun asShared() = this

    internal fun isOnlyMask() = isMask

    companion object {
        /** That of the pictures drawn here: two pixels for each dp. */
        const val SHARP = 320

        @Suppress("UNUSED_PARAMETER")
        fun createBitmap(
            width: Int,
            height: Int,
            config: Config,
        ) = Bitmap(max(1, width), max(1, height))

        fun createScaledBitmap(
            source: Bitmap,
            width: Int,
            height: Int,
            isSmooth: Boolean,
        ): Bitmap {
            val scaled = Bitmap(width, height)
            if (!isSmooth) {
                CGContextSetInterpolationQuality(scaled.context, kCGInterpolationNone)
            }
            source.withImage { Canvas(scaled).drawImage(it, RectF(0f, 0f, width.toFloat(), height.toFloat())) }
            return scaled
        }
    }
}

class Canvas(
    private val bitmap: Bitmap,
) {
    // Not a value of its own, because it goes with the bitmap.
    internal val context get() = bitmap.context

    /** For each time it was saved, whether what follows is a layer of its own. */
    private val saved = mutableListOf<Boolean>()

    fun save(): Int {
        CGContextSaveGState(context)
        saved += false
        return saved.lastIndex
    }

    /** What follows is drawn by itself first, and then all of it as [paint] says. */
    @Suppress("UNUSED_PARAMETER")
    fun saveLayer(
        bounds: RectF?,
        paint: Paint?,
    ): Int {
        CGContextSaveGState(context)
        if (paint != null) {
            CGContextSetAlpha(context, paint.alpha / 255.0)
            CGContextSetBlendMode(context, paint.blendMode.value)
        }
        CGContextBeginTransparencyLayer(context, null)
        saved += true
        return saved.lastIndex
    }

    fun restoreToCount(count: Int) {
        while (saved.size > count) {
            if (saved.removeAt(saved.lastIndex)) CGContextEndTransparencyLayer(context)
            CGContextRestoreGState(context)
        }
    }

    internal inline fun saved(draw: () -> Unit) {
        val count = save()
        draw()
        restoreToCount(count)
    }

    fun translate(
        x: Float,
        y: Float,
    ) = CGContextTranslateCTM(context, x.toDouble(), y.toDouble())

    fun scale(
        x: Float,
        y: Float,
    ) = CGContextScaleCTM(context, x.toDouble(), y.toDouble())

    fun rotate(
        degrees: Float,
        x: Float,
        y: Float,
    ) {
        translate(x, y)
        CGContextRotateCTM(context, degrees * PI / 180)
        translate(-x, -y)
    }

    internal fun clip(path: Path) {
        CGContextAddPath(context, path.value)
        CGContextClip(context)
    }

    internal fun clip(rect: RectF) = CGContextClipToRect(context, rect.toApple())

    fun drawPath(
        path: Path,
        paint: Paint,
    ) = blurred(paint.maskFilter, paint.color) {
        CGContextSetBlendMode(context, paint.blendMode.value)
        CGContextAddPath(context, path.value)
        val isStroke = paint.style == Paint.Style.STROKE
        if (isStroke) {
            CGContextSetLineWidth(context, paint.strokeWidth.toDouble())
            CGContextSetLineJoin(context, paint.strokeJoin.value)
            CGContextSetLineCap(context, paint.strokeCap)
        }
        val gradient = paint.shader
        val color = paint.color
        when {
            gradient != null -> {
                if (isStroke) CGContextReplacePathWithStrokedPath(context)
                CGContextClip(context)
                gradient.fill(context)
            }

            isStroke -> {
                CGContextSetRGBStrokeColor(context, part(color, 16), part(color, 8), part(color, 0), part(color, 24))
                CGContextStrokePath(context)
            }

            else -> {
                setFill(color)
                when (path.fillType) {
                    Path.FillType.WINDING -> {
                        CGContextFillPath(context)
                    }

                    Path.FillType.EVEN_ODD -> {
                        CGContextEOFillPath(context)
                    }

                    // All around it, and what is inside twice.
                    Path.FillType.INVERSE_WINDING -> {
                        val around = checkNotNull(CGPathCreateMutable())
                        CGPathAddRect(around, null, CGContextGetClipBoundingBox(context))
                        CGContextAddPath(context, around)
                        CGPathRelease(around)
                        CGContextEOFillPath(context)
                    }
                }
            }
        }
    }

    fun drawCircle(
        x: Float,
        y: Float,
        radius: Float,
        paint: Paint,
    ) = drawPath(Path().apply { addOval(RectF(x - radius, y - radius, x + radius, y + radius)) }, paint)

    fun drawRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        paint: Paint,
    ) = drawPath(Path().apply { addRoundRect(RectF(left, top, right, bottom), 0f) }, paint)

    fun drawBitmap(
        bitmap: Bitmap,
        left: Float,
        top: Float,
        paint: Paint?,
    ) = tinted(paint?.color.takeIf { bitmap.isOnlyMask() }) {
        bitmap.withImage { drawImage(it, RectF(left, top, left + bitmap.width, top + bitmap.height)) }
    }

    /** Apple draws pictures from the bottom up. */
    internal fun drawImage(
        image: CGImageRef,
        place: RectF,
    ) = saved {
        translate(place.left, place.bottom)
        scale(1f, -1f)
        CGContextDrawImage(context, CGRectMake(0.0, 0.0, place.width.toDouble(), place.height.toDouble()), image)
    }

    private fun setFill(color: Int) =
        CGContextSetRGBFillColor(context, part(color, 16), part(color, 8), part(color, 0), part(color, 24))

    /** What [draw] draws, all in [color]. As it is without one. */
    internal fun tinted(
        color: Int?,
        draw: () -> Unit,
    ) {
        if (color == null) return draw()
        val count = saveLayer(null, null)
        draw()
        CGContextSetBlendMode(context, CGBlendMode.kCGBlendModeSourceIn)
        setFill(color)
        CGContextFillRect(context, CGContextGetClipBoundingBox(context))
        restoreToCount(count)
    }

    /** With a shadow of [color] around what [draw] draws, spread as far as [blur] says. */
    internal fun shaded(
        blur: BlurMaskFilter,
        color: Int,
        moveX: Double = 0.0,
        draw: () -> Unit,
    ) = saved {
        val shadow =
            CGColorCreate(
                colors,
                kotlinx.cinterop.cValuesOf(part(color, 16), part(color, 8), part(color, 0), part(color, 24)),
            )
        // Apple counts it in pixels whatever the scale is, and twice as large.
        val scale = CGContextGetCTM(context).useContents { abs(a) + abs(b) }
        CGContextSetShadowWithColor(context, CGSizeMake(moveX, 0.0), 2 * blur.spread * scale, shadow)
        CGColorRelease(shadow)
        draw()
    }

    /** Apple blurs only shadows. So this shows the shadow of what is drawn out of sight. */
    internal fun blurred(
        blur: BlurMaskFilter?,
        color: Int,
        draw: () -> Unit,
    ) {
        if (blur == null) return saved { draw() }
        shaded(blur, color, moveX = -FAR) {
            val now = CGContextGetCTM(context)
            val moved = CGAffineTransformConcat(now, CGAffineTransformMakeTranslation(FAR, 0.0))
            CGContextConcatCTM(context, CGAffineTransformConcat(moved, CGAffineTransformInvert(now)))
            draw()
        }
    }

    private companion object {
        /** In pixels, farther than any picture here is wide. */
        const val FAR = 20_000.0
    }
}

internal fun RectF.toApple() = CGRectMake(left.toDouble(), top.toDouble(), width.toDouble(), height.toDouble())

internal val CGImageRef.size get() = CGImageGetWidth(this).toInt() to CGImageGetHeight(this).toInt()
