@file:Suppress("PackageDirectoryMismatch")

package android.graphics.drawable

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Gradient
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.size
import android.view.Gravity
import android.view.animation.Pose
import android.view.animation.lengthOf
import org.w3c.dom.Element
import org.w3c.dom.parseXml
import platform.CoreFoundation.CFDataRef
import platform.CoreFoundation.CFRelease
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGLineCap
import platform.Foundation.CFBridgingRetain
import platform.ImageIO.CGImageSourceCreateImageAtIndex
import platform.ImageIO.CGImageSourceCreateWithData
import java.io.File
import kotlin.experimental.ExperimentalNativeApi
import kotlin.math.roundToInt
import kotlin.native.ref.createCleaner

/** A picture that can be drawn at any size. Its own one is in pixels, and -1 when it has none. */
abstract class Drawable {
    abstract val intrinsicWidth: Int
    abstract val intrinsicHeight: Int
    protected var bounds = RectF(0f, 0f, 0f, 0f)
        private set
    private var tint: Int? = null

    fun setTint(color: Int) {
        tint = color
    }

    fun setBounds(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ) = place(RectF(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat()))

    internal open fun place(bounds: RectF) {
        this.bounds = bounds
    }

    fun draw(canvas: Canvas) = canvas.tinted(tint) { drawPlain(canvas) }

    protected abstract fun drawPlain(canvas: Canvas)
}

/** One that moves, as its level goes from 0 to 1. It is [picture], which stands as [poseAt] says. */
internal abstract class MovingDrawable : Drawable() {
    abstract val picture: Drawable
    override val intrinsicWidth = -1
    override val intrinsicHeight = -1

    abstract fun poseAt(
        level: Double,
        width: Float,
        height: Float,
    ): Pose

    override fun place(bounds: RectF) {
        super.place(bounds)
        picture.place(bounds)
    }

    override fun drawPlain(canvas: Canvas) = picture.draw(canvas)
}

private class RotateDrawable(
    private val root: Element,
    override val picture: Drawable,
) : MovingDrawable() {
    override fun poseAt(
        level: Double,
        width: Float,
        height: Float,
    ): Pose {
        val from = root.android("fromDegrees").toDouble()
        val degrees = from + (root.android("toDegrees").toDouble() - from) * level
        return Pose.turned(degrees, root.lengthOf("pivotX", width), root.lengthOf("pivotY", height))
    }
}

/** Always the same picture here, which is only more or less see-through at each level. */
private class LevelListDrawable(
    root: Element,
    override val picture: Drawable,
    opacityOf: (Element) -> Double,
) : MovingDrawable() {
    private val steps =
        root.children.map { it.android("maxLevel").toDouble() / HIGHEST to opacityOf(it.children.single()) }

    override fun poseAt(
        level: Double,
        width: Float,
        height: Float,
    ) = Pose(opacity = steps.first { (highest, _) -> level <= highest }.second)

    private companion object {
        const val HIGHEST = 10_000
    }
}

private class ColorDrawable(
    private val color: Int,
) : Drawable() {
    override val intrinsicWidth = -1
    override val intrinsicHeight = -1

    override fun drawPlain(canvas: Canvas) =
        canvas.drawPath(
            Path().apply { addRoundRect(bounds, 0f) },
            Paint().also {
                it.color =
                    color
            },
        )
}

/** Its [layers] from back to front, all of the same size. */
class LayerDrawable(
    private val layers: Array<Drawable?>,
) : Drawable() {
    override val intrinsicWidth = layers.maxOf { it?.intrinsicWidth ?: -1 }
    override val intrinsicHeight = layers.maxOf { it?.intrinsicHeight ?: -1 }

    override fun place(bounds: RectF) {
        super.place(bounds)
        layers.forEach { it?.place(bounds) }
    }

    override fun drawPlain(canvas: Canvas) = layers.forEach { it?.draw(canvas) }
}

/** A picture to show, which is only read once it is drawn. */
class Icon private constructor(
    private val load: () -> Drawable,
) {
    private var tint: Int? = null

    fun setTint(color: Int) = apply { tint = color }

    @Suppress("UNUSED_PARAMETER")
    fun loadDrawable(context: Context): Drawable = load().also { drawable -> tint?.let(drawable::setTint) }

    companion object {
        fun createWithResource(
            context: Context,
            id: Int,
        ) = Icon { checkNotNull(context.getDrawable(id)) }

        fun createWithBitmap(bitmap: Bitmap) = Icon { BitmapDrawable(bitmap) }
    }
}

private class BitmapDrawable(
    private val bitmap: Bitmap,
) : Drawable() {
    override val intrinsicWidth = bitmap.width * Bitmap.SHARP / bitmap.density
    override val intrinsicHeight = bitmap.height * Bitmap.SHARP / bitmap.density

    override fun drawPlain(canvas: Canvas) = bitmap.withImage { canvas.drawImage(it, bounds) }
}

/** A picture from a file. A dp has [sharpness] of its pixels, and [density] of those here. */
@OptIn(ExperimentalNativeApi::class)
private class ImageDrawable(
    private val image: CGImageRef,
    sharpness: Float,
    density: Float,
    /** Beside and below each other instead of stretched. */
    val isRepeated: Boolean,
) : Drawable() {
    @Suppress("unused")
    private val cleaner = createCleaner(image) { CGImageRelease(it) }
    override val intrinsicWidth = (image.size.first / sharpness * density).roundToInt()
    override val intrinsicHeight = (image.size.second / sharpness * density).roundToInt()

    override fun drawPlain(canvas: Canvas) {
        if (!isRepeated) return canvas.drawImage(image, bounds)
        canvas.saved {
            canvas.clip(bounds)
            var top = bounds.top
            while (top < bounds.bottom) {
                var left = bounds.left
                while (left < bounds.right) {
                    canvas.drawImage(image, RectF(left, top, left + intrinsicWidth, top + intrinsicHeight))
                    left += intrinsicWidth
                }
                top += intrinsicHeight
            }
        }
    }
}

private class VectorDrawable(
    private val root: Element,
    private val resources: Resources,
) : Drawable() {
    private val density = resources.displayMetrics.density
    override val intrinsicWidth = (resources.sizeOf(root.android("width")) * density).roundToInt()
    override val intrinsicHeight = (resources.sizeOf(root.android("height")) * density).roundToInt()

    override fun drawPlain(canvas: Canvas) =
        canvas.saved {
            canvas.translate(bounds.left, bounds.top)
            canvas.scale(
                bounds.width / root.android("viewportWidth").toFloat(),
                bounds.height / root.android("viewportHeight").toFloat(),
            )
            canvas.drawParts(root)
        }

    private fun Canvas.drawParts(group: Element) {
        for (part in group.children) {
            when (part.tagName) {
                "group" -> saved { drawParts(part) }
                "clip-path" -> clip(pathOf(part.android("pathData")))
                "path" -> drawPart(part)
            }
        }
    }

    private fun Canvas.drawPart(part: Element) {
        val path = pathOf(part.android("pathData"))
        if (part.android("fillType") == "evenOdd") path.fillType = Path.FillType.EVEN_ODD
        paintOf(part, "fill")?.let { drawPath(path, it) }
        paintOf(part, "stroke")?.let { paint ->
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = part.android("strokeWidth").toFloatOrNull() ?: 0f
            if (part.android("strokeLineCap") == "round") paint.strokeCap = CGLineCap.kCGLineCapRound
            if (part.android("strokeLineJoin") == "round") paint.strokeJoin = Paint.Join.ROUND
            drawPath(path, paint)
        }
    }

    /** Null for a part that has none of this [kind], "fill" or "stroke". */
    private fun paintOf(
        part: Element,
        kind: String,
    ): Paint? {
        val paint = Paint()
        val gradient =
            part.children
                .find { it.getAttribute("name") == "android:${kind}Color" }
                ?.children
                ?.find { it.tagName == "gradient" }
        val color = part.android("${kind}Color")
        when {
            gradient != null -> paint.shader = resources.gradientOf(gradient)
            color.isEmpty() -> return null
            else -> paint.color = resources.colorOf(color)
        }
        part.android("${kind}Alpha").toFloatOrNull()?.let { paint.alpha = (paint.alpha * it).roundToInt() }
        return paint
    }
}

/** With its points where they are in the picture. */
private fun Resources.gradientOf(gradient: Element): Gradient {
    fun number(name: String) = gradient.android(name).toFloatOrNull() ?: 0f
    val stops = gradient.children.filter { it.tagName == "item" }
    val (colors, positions) =
        if (stops.isEmpty()) {
            gradient.ownColors(this)
        } else {
            stops.map { colorOf(it.android("color")) } to stops.map { it.android("offset").toFloat() }
        }
    return if (gradient.android("type") == "radial") {
        RadialGradient(
            number("centerX"),
            number("centerY"),
            number("gradientRadius"),
            colors.toIntArray(),
            positions.toFloatArray(),
        )
    } else {
        LinearGradient(
            number("startX"),
            number("startY"),
            number("endX"),
            number("endY"),
            colors.toIntArray(),
            positions.toFloatArray(),
            Shader.TileMode.CLAMP,
        )
    }
}

/** From the start, over a center if there is one, to the end. */
private fun Element.ownColors(resources: Resources): Pair<List<Int>, List<Float>> {
    val colors = listOf("startColor", "centerColor", "endColor").map(::android).filter(String::isNotEmpty)
    return colors.map(resources::colorOf) to List(colors.size) { it / (colors.size - 1f) }
}

private class ShapeDrawable(
    private val root: Element,
    private val resources: Resources,
) : Drawable() {
    private val density = resources.displayMetrics.density
    override val intrinsicWidth = pixels("size", "width") ?: -1
    override val intrinsicHeight = pixels("size", "height") ?: -1

    private fun part(name: String) = root.children.find { it.tagName == name }

    private fun pixels(
        part: String,
        attribute: String,
    ): Int? =
        part(part)?.android(attribute)?.takeIf(String::isNotEmpty)?.let {
            (resources.sizeOf(it) * density).roundToInt()
        }

    override fun drawPlain(canvas: Canvas) {
        part("solid")?.let { solid ->
            canvas.drawPath(outline(), Paint().apply { color = resources.colorOf(solid.android("color")) })
        }
        part("gradient")?.let { gradient ->
            canvas.drawPath(outline(), Paint().apply { shader = shaderOf(gradient) })
        }
        part("stroke")?.let { stroke ->
            val paint = Paint()
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = resources.sizeOf(stroke.android("width")) * density
            paint.color = resources.colorOf(stroke.android("color"))
            canvas.drawPath(outline(inset = paint.strokeWidth / 2), paint)
        }
    }

    /** The line around it, which also cuts what a view shows in it. */
    fun outline(inset: Float = 0f): Path {
        val inside = bounds.run { RectF(left + inset, top + inset, right - inset, bottom - inset) }
        return Path().apply {
            if (root.android("shape") == "oval") {
                addOval(inside)
            } else {
                addRoundRect(inside, (pixels("corners", "radius") ?: 0) - inset)
            }
        }
    }

    private fun shaderOf(gradient: Element): Gradient {
        val (colors, positions) = gradient.ownColors(resources)
        if (gradient.android("type") == "radial") {
            val radius = gradient.android("gradientRadius")
            check(radius.endsWith("%p")) { "Only a share of the size is known here" }
            return RadialGradient(
                bounds.left + bounds.width * gradient.android("centerX").toFloat(),
                bounds.top + bounds.height * gradient.android("centerY").toFloat(),
                minOf(bounds.width, bounds.height) * radius.removeSuffix("%p").toFloat() / 100,
                colors.toIntArray(),
                positions.toFloatArray(),
            )
        }
        val (endX, endY) =
            when (gradient.android("angle")) {
                "270" -> bounds.left to bounds.bottom
                "315" -> bounds.right to bounds.bottom
                "", "0" -> bounds.right to bounds.top
                else -> error("This direction isn't known here")
            }
        return LinearGradient(
            bounds.left,
            bounds.top,
            endX,
            endY,
            colors.toIntArray(),
            positions.toFloatArray(),
            Shader.TileMode.CLAMP,
        )
    }
}

/** Pictures on top of each other, each in a part of the whole. */
private class LayerListDrawable(
    root: Element,
    private val reader: PictureReader,
) : Drawable() {
    private val items = root.children.map { it to reader.pictureIn(it) }
    override val intrinsicWidth = -1
    override val intrinsicHeight = -1

    override fun place(bounds: RectF) {
        super.place(bounds)
        for ((item, picture) in items) {
            fun size(name: String) = item.android(name).takeIf(String::isNotEmpty)?.let(reader::pixelsOf)
            val left = bounds.left + (size("left") ?: 0f)
            val top = bounds.top + (size("top") ?: 0f)
            val roomX = bounds.right - (size("right") ?: 0f) - left
            val roomY = bounds.bottom - (size("bottom") ?: 0f) - top
            val width = size("width") ?: roomX
            val height = size("height") ?: roomY
            val gravity = Gravity.of(item.android("gravity"))
            val x = left + Gravity.before(gravity, roomX - width)
            val y = top + Gravity.above(gravity, roomY - height)
            picture.place(RectF(x, y, x + width, y + height))
        }
    }

    override fun drawPlain(canvas: Canvas) = items.forEach { (_, picture) -> picture.draw(canvas) }
}

/** Reads the pictures of the Android app from its [folder] of resources. */
internal class PictureReader(
    private val folder: File,
    private val resources: Resources,
) {
    fun pixelsOf(size: String): Float = resources.sizeOf(size) * resources.displayMetrics.density

    fun read(
        name: String,
        isRepeated: Boolean = false,
    ): Drawable {
        val drawn = File(folder, "drawable/$name.xml")
        if (drawn.exists()) return drawableOf(parseXml(drawn.readText()))
        val (file, sharpness) =
            SHARPNESS.firstNotNullOf { (qualifier, sharpness) ->
                listOf("webp", "png")
                    .map { File(folder, "drawable-$qualifier/$name.$it") }
                    .find(File::exists)
                    ?.let { it to sharpness }
            }
        val data = CFBridgingRetain(file.readData())

        @Suppress("UNCHECKED_CAST")
        val source = CGImageSourceCreateWithData(data as CFDataRef?, null)
        val image = checkNotNull(CGImageSourceCreateImageAtIndex(source, 0u, null)) { "Could not read $name" }
        CFRelease(source)
        CFRelease(data)
        return ImageDrawable(image, sharpness, resources.displayMetrics.density, isRepeated)
    }

    /** What the [item] of a layer list names or holds. */
    fun pictureIn(item: Element): Drawable {
        val name = item.android("drawable")
        return if (name.isEmpty()) drawableOf(item.children.single()) else read(name.substringAfter('/'))
    }

    private fun drawableOf(root: Element): Drawable =
        when (root.tagName) {
            "vector" -> VectorDrawable(root, resources)
            "shape" -> ShapeDrawable(root, resources)
            "layer-list" -> LayerListDrawable(root, this)
            "rotate" -> RotateDrawable(root, pictureIn(root))
            "level-list" -> levelsOf(root)
            "bitmap" -> read(root.android("src").substringAfter('/'), isRepeated = root.android("tileMode") == "repeat")
            else -> error("Pictures of the kind ${root.tagName} aren't known here")
        }

    private fun levelsOf(root: Element): Drawable {
        val first =
            root.children
                .first()
                .children
                .single()
        if (first.tagName !=
            "color"
        ) {
            return LevelListDrawable(root, drawableOf(first)) { it.android("alpha").toDouble() }
        }

        fun colorOf(item: Element) = resources.colorOf(item.android("color"))
        return LevelListDrawable(
            root,
            ColorDrawable(colorOf(first) or Color.BLACK),
        ) { Color.alpha(colorOf(it)) / 255.0 }
    }

    private companion object {
        /** By folder, how many pixels a dp has in its pictures. */
        val SHARPNESS = listOf("xxxhdpi" to 4f, "xxhdpi" to 3f, "xhdpi" to 2f, "mdpi" to 1f)
    }
}

private fun Element.android(name: String): String = getAttribute("android:$name")

/** How large the picture is that is there again and again, if it is such a one. */
internal fun Drawable.tileOrNull(): RectF? =
    (this as? ImageDrawable)?.takeIf { it.isRepeated }?.run {
        RectF(0f, 0f, intrinsicWidth.toFloat(), intrinsicHeight.toFloat())
    }

internal val Drawable.isOneColor get() = this is ColorDrawable

/** What a view of this background cuts off, if anything. */
internal fun Drawable.outlineOrNull(): Path? = (this as? ShapeDrawable)?.outline()
