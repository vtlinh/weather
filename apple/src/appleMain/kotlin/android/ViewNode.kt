@file:Suppress("PackageDirectoryMismatch")

package android.widget

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.graphics.TextLine
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.MovingDrawable
import android.graphics.drawable.isOneColor
import android.graphics.drawable.outlineOrNull
import android.graphics.drawable.tileOrNull
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.view.Gravity
import android.view.animation.Animation
import android.view.animation.Movement
import android.view.animation.Pose
import org.w3c.dom.Element
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** How large a view may be from side to side or from top to bottom, in pixels. */
internal class Room(
    val size: Float,
    /** Whether it has to be as large as that. */
    val isExact: Boolean,
) {
    fun without(used: Float) = Room(max(0f, size - used), isExact)

    fun fit(wanted: Float) = if (isExact) size else min(wanted, size)
}

/** From side to side or from top to bottom: what Android's layouts treat in the same way in both directions. */
internal enum class Axis { X, Y }

/**
 * A view of a layout, which it reads, sizes and draws as Android does. It knows only what the widget's layouts use, and
 * fails for a kind of view that it doesn't know.
 */
internal class ViewNode(
    element: Element,
    private val resources: Resources,
) {
    private val kind = element.tagName
    private val attributes = resources.attributesOf(element)
    val id = attribute("id")?.let(resources::numberOf) ?: 0
    private val density = resources.displayMetrics.density

    val children = element.children.map { ViewNode(it, resources) }.toMutableList()
    var isShown = attribute("visibility") != "gone"
    var text: CharSequence = ""
    var textColor = attribute("textColor")?.let(resources::colorOf) ?: 0
    var gravity = Gravity.of(attribute("gravity"))
    var weightSum = attribute("weightSum")?.toFloat()
    var alpha = 1f

    /** In degrees, around its middle. */
    var rotation = 0f
    var tint: Int? = null
    var description =
        attribute(
            "contentDescription",
        )?.let(resources::numberOf)?.takeIf { it != 0 }?.let(resources::textOf)
    var click: String? = null
    var image: Drawable? = pictureOf("src")
    private val background = pictureOf("background")
    private val moving = pictureOf("indeterminateDrawable") as MovingDrawable?
    private val animation = attribute("inAnimation")?.let(resources::animationOf)
    private val layoutGravity = Gravity.of(attribute("layout_gravity"))
    private val weight = attribute("layout_weight")?.toFloat() ?: 0f

    var width = 0f
        private set
    var height = 0f
        private set

    /** In the view around it. */
    private var x = 0f
    private var y = 0f

    init {
        check(kind in KINDS) { "Views of the kind $kind aren't known here" }
    }

    private fun attribute(name: String): String? = attributes["android:$name"]

    private fun pictureOf(name: String): Drawable? =
        attribute(name)?.let { resources.drawableOf(it.substringAfter('/')) }

    /** The first of these that is there, in pixels. */
    private fun pixels(vararg names: String): Float =
        names.firstNotNullOfOrNull(::attribute)?.let { resources.sizeOf(it) * density } ?: 0f

    private fun paddingBefore(axis: Axis) =
        if (axis == Axis.X) {
            pixels("paddingStart", "paddingLeft", "paddingHorizontal", "padding")
        } else {
            pixels("paddingTop", "paddingVertical", "padding")
        }

    private fun paddingOf(axis: Axis) =
        paddingBefore(axis) +
            if (axis == Axis.X) {
                pixels("paddingEnd", "paddingRight", "paddingHorizontal", "padding")
            } else {
                pixels("paddingBottom", "paddingVertical", "padding")
            }

    private fun marginBefore(axis: Axis) =
        if (axis == Axis.X) {
            pixels("layout_marginStart", "layout_marginLeft")
        } else {
            pixels("layout_marginTop")
        }

    private fun marginOf(axis: Axis) =
        marginBefore(axis) +
            if (axis == Axis.X) {
                pixels("layout_marginEnd", "layout_marginRight")
            } else {
                pixels("layout_marginBottom")
            }

    private fun wanted(axis: Axis) = checkNotNull(attribute(if (axis == Axis.X) "layout_width" else "layout_height"))

    private fun sizeOf(axis: Axis) = if (axis == Axis.X) width else height

    /** The room for this view, of that in the one around it. */
    private fun roomIn(
        room: Room,
        axis: Axis,
    ): Room {
        val left = room.without(marginOf(axis))
        return when (val wanted = wanted(axis)) {
            "match_parent" -> left
            "wrap_content" -> Room(left.size, isExact = false)
            else -> Room(resources.sizeOf(wanted) * density, isExact = true)
        }
    }

    fun find(id: Int): ViewNode? = if (this.id == id) this else children.firstNotNullOfOrNull { it.find(id) }

    private val shownChildren get() = children.filter { it.isShown }

    fun layOut(
        width: Float,
        height: Float,
    ) = measure(Room(width, isExact = true), Room(height, isExact = true))

    private fun measure(
        x: Room,
        y: Room,
    ) {
        when (kind) {
            "LinearLayout" -> if (attribute("orientation") == "vertical") line(Axis.Y, y, x) else line(Axis.X, x, y)
            "RelativeLayout" -> relate(x, y)
            "TextView" -> measureText(x, y)
            "ImageView" -> measureImage(x, y)
            else -> stack(x, y)
        }
    }

    private fun setSize(
        axis: Axis,
        size: Float,
    ) = if (axis == Axis.X) width = size else height = size

    private fun setPlace(
        axis: Axis,
        place: Float,
    ) = if (axis == Axis.X) x = place else y = place

    private fun measureIn(
        axis: Axis,
        along: Room,
        across: Room,
    ) = if (axis == Axis.X) measure(along, across) else measure(across, along)

    /** One child after the other, [along] the line. Those with a weight share out what is left, or missing. */
    private fun line(
        axis: Axis,
        along: Room,
        across: Room,
    ) {
        val otherAxis = if (axis == Axis.X) Axis.Y else Axis.X
        val inside = along.without(paddingOf(axis))
        val insideAcross = across.without(paddingOf(otherAxis))
        val shown = shownChildren

        // Such a child has nothing of its own, only its share.
        fun ViewNode.isOnlyShare() = weight > 0 && along.isExact && wanted(axis) == "0dp"
        var used = shown.sumOf { it.marginOf(axis).toDouble() }.toFloat()
        for (child in shown.filterNot { it.isOnlyShare() }) {
            val hasShare = child.weight > 0 && child.wanted(axis) == "0dp"
            // One that shares may be larger than its room at first, because what is missing is shared out below.
            val left = if (shown.any { it.weight > 0 }) inside.size else max(0f, inside.size - used)
            val room =
                if (hasShare) {
                    Room(
                        left,
                        isExact = false,
                    )
                } else {
                    child.roomIn(Room(left + child.marginOf(axis), true), axis)
                }
            child.measureIn(axis, room, child.roomIn(insideAcross, otherAxis))
            used += child.sizeOf(axis)
        }
        val size = along.fit(used + paddingOf(axis))
        var left = size - paddingOf(axis) - used
        var weights = weightSum ?: shown.sumOf { it.weight.toDouble() }.toFloat()
        for (child in shown.filter { it.weight > 0 }) {
            val share = if (weights > 0) left * child.weight / weights else 0f
            weights -= child.weight
            left -= share
            val before = if (child.isOnlyShare()) 0f else child.sizeOf(axis)
            val room = Room(max(0f, before + share), isExact = true)
            child.measureIn(axis, room, child.roomIn(insideAcross, otherAxis))
        }
        val acrossSize =
            if (across.isExact) {
                across.size
            } else {
                // Those that want to be as large as this one don't say how large that is.
                val wraps = shown.filter { it.wanted(otherAxis) != "match_parent" }.ifEmpty { shown }
                across.fit(
                    (wraps.maxOfOrNull { it.sizeOf(otherAxis) + it.marginOf(otherAxis) } ?: 0f) + paddingOf(otherAxis),
                )
            }
        if (!across.isExact) {
            val exact = Room(acrossSize - paddingOf(otherAxis), isExact = true)
            for (child in shown.filter { it.wanted(otherAxis) == "match_parent" }) {
                child.measureIn(axis, Room(child.sizeOf(axis), isExact = true), child.roomIn(exact, otherAxis))
            }
        }
        setSize(axis, size)
        setSize(otherAxis, acrossSize)

        val filled = shown.sumOf { (it.sizeOf(axis) + it.marginOf(axis)).toDouble() }.toFloat()
        val room = size - paddingOf(axis) - filled
        var at =
            paddingBefore(axis) + if (axis == Axis.X) Gravity.before(gravity, room) else Gravity.above(gravity, room)
        for (child in shown) {
            child.setPlace(axis, at + child.marginBefore(axis))
            at += child.sizeOf(axis) + child.marginOf(axis)
            val itsGravity = if (child.layoutGravity != 0) child.layoutGravity else gravity
            child.placeAcross(otherAxis, acrossSize, paddingBefore(otherAxis), paddingOf(otherAxis), itsGravity)
        }
    }

    private fun placeAcross(
        axis: Axis,
        size: Float,
        paddingBefore: Float,
        padding: Float,
        gravity: Int,
    ) {
        val room = size - padding - sizeOf(axis) - marginOf(axis)
        val before = if (axis == Axis.X) Gravity.before(gravity, room) else Gravity.above(gravity, room)
        setPlace(axis, paddingBefore + marginBefore(axis) + before)
    }

    /** All children on top of each other. */
    private fun stack(
        x: Room,
        y: Room,
    ) {
        val rooms = mapOf(Axis.X to x, Axis.Y to y)
        val inside = rooms.mapValues { (axis, room) -> room.without(paddingOf(axis)) }
        for (child in shownChildren) {
            child.measure(
                child.roomIn(inside.getValue(Axis.X), Axis.X),
                child.roomIn(inside.getValue(Axis.Y), Axis.Y),
            )
        }
        for ((axis, room) in rooms) {
            val largest = shownChildren.maxOfOrNull { it.sizeOf(axis) + it.marginOf(axis) } ?: 0f
            setSize(axis, room.fit(largest + paddingOf(axis)))
        }
        for (child in shownChildren) {
            for (axis in Axis.entries) {
                child.placeAcross(axis, sizeOf(axis), paddingBefore(axis), paddingOf(axis), child.layoutGravity)
            }
        }
    }

    /** Children that begin or end where another one does. Each stands after those that it names. */
    private fun relate(
        x: Room,
        y: Room,
    ) {
        check(x.isExact && y.isExact) { "Only one of a given size is known here" }
        width = x.size
        height = y.size
        for (child in shownChildren) {
            fun other(attribute: String) =
                child.attribute(attribute)?.let { name -> shownChildren.find { it.id == resources.numberOf(name) } }
            val start = other("layout_toEndOf")?.run { this.x + width }
            val end = other("layout_toStartOf")?.x ?: width
            child.measure(child.roomIn(Room(end - (start ?: 0f), true), Axis.X), child.roomIn(y, Axis.Y))
            child.x = start ?: 0f
        }
    }

    private fun measureImage(
        x: Room,
        y: Room,
    ) {
        val image = image
        val wide = max(0, image?.intrinsicWidth ?: 0).toFloat()
        val high = max(0, image?.intrinsicHeight ?: 0).toFloat()
        height = y.fit(high + paddingOf(Axis.Y))
        val isAdjusted = attribute("adjustViewBounds") == "true" && !x.isExact && high > 0
        val ownWidth = if (isAdjusted) (height - paddingOf(Axis.Y)) * wide / high else wide
        width = x.fit(ownWidth + paddingOf(Axis.X))
    }

    private fun measureText(
        x: Room,
        y: Room,
    ) {
        val line = if (x.isExact && y.isExact) null else textLine(Float.MAX_VALUE, Float.MAX_VALUE)
        width = if (x.isExact) x.size else x.fit(checkNotNull(line).width + paddingOf(Axis.X))
        height = if (y.isExact) y.size else y.fit(checkNotNull(line).run { ascent + descent } + paddingOf(Axis.Y))
    }

    /** As large as fits into this room, or as its size says. */
    private fun textLine(
        width: Float,
        height: Float,
    ): TextLine {
        val typeface = Typeface.create(attribute("fontFamily"), Typeface.NORMAL)

        fun line(size: Float) = TextLine(text, size, typeface)
        if (attribute("autoSizeTextType") != "uniform") return line(pixels("textSize"))
        val smallest = pixels("autoSizeMinTextSize")
        val one = line(MEASURED)
        val size = floor(MEASURED * height / (one.ascent + one.descent))
        var fitting = line(size.coerceIn(smallest, pixels("autoSizeMaxTextSize")))
        // More than once, because Apple spaces the letters of a smaller text wider.
        while (fitting.width > width && fitting.size > smallest) {
            val smaller = min(fitting.size - 1, floor(fitting.size * width / fitting.width))
            fitting = line(max(smaller, smallest))
        }
        return fitting
    }

    /** This text without its end, so that it fits into [width]. */
    private fun shortened(
        line: TextLine,
        width: Float,
        height: Float,
    ): TextLine {
        val whole = text
        if (line.width <= width || attribute("ellipsize") != "end") return line
        val style = (whole as? Spanned)?.spans?.firstOrNull()?.span
        var count = whole.length
        var shorter = line
        while (count > 0 && shorter.width > width) {
            count--
            text =
                SpannableStringBuilder(whole.toString().take(count).trimEnd() + "…").also { shown ->
                    style?.let { shown.setSpan(it, 0, shown.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
                }
            shorter = textLine(Float.MAX_VALUE, height).takeIf { it.width <= width } ?: textLine(width, height)
        }
        text = whole
        return shorter
    }

    fun draw(canvas: Canvas) {
        if (!isShown || alpha == 0f) return
        val count = canvas.save()
        canvas.translate(x, y)
        if (alpha < 1) canvas.saveLayer(null, android.graphics.Paint().also { it.alpha = (alpha * 255).toInt() })
        val all = RectF(0f, 0f, width, height)
        background?.place(all)
        if (attribute("clipToOutline") == "true") background?.outlineOrNull()?.let(canvas::clip)
        background?.draw(canvas)
        when (kind) {
            "TextView" -> drawText(canvas)
            "ImageView" -> drawImage(canvas)
            else -> children.forEach { it.draw(canvas) }
        }
        canvas.restoreToCount(count)
    }

    private val hasMoving: Boolean
        get() = isShown && (moving != null || animation != null || children.any { it.hasMoving })

    /** This view as pictures from back to front, of which some move. */
    fun layers(): List<Layer> =
        Layers(density)
            .also { layers ->
                addTo(layers, layers.stillPicture(place()), true)
            }.toList()

    private fun place(
        left: Float = 0f,
        top: Float = 0f,
    ) = RectF(left, top, left + width, top + height)

    /**
     * Adds to [layers] what moves in this view, and draws the rest on the picture [still] below that. [left] and [top] are
     * where the view around it is, and [isCut] says whether nothing may leave this one.
     */
    private fun addTo(
        layers: Layers,
        still: Layers.Still,
        isCut: Boolean,
        left: Float = 0f,
        top: Float = 0f,
    ) {
        if (!isShown || alpha == 0f) return
        if (!hasMoving) return still.draw(left, top, ::draw)
        val place = place(left + x, top + y)
        val outline = background?.takeIf { attribute("clipToOutline") == "true" }
        when {
            moving != null -> {
                layers.add(movingLayer(moving, place))
            }

            animation != null -> {
                val inside = Layers(density)
                children.forEach { inside.add(it.animatedLayer(animation, attribute("flipInterval"))) }
                layers.add(Layer(place, density, isCut = isCut, layers = inside.toList()))
            }

            alpha < 1 || outline != null -> {
                val inside = Layers(density)
                val own = inside.stillPicture(place())
                addPartsTo(inside, own, 0f, 0f)
                val corner = if (outline == null) 0f else resources.sizeOf("@dimen/widget_corner") * density
                layers.add(Layer(place, density, alpha, corner, isCut = outline != null, layers = inside.toList()))
            }

            else -> {
                addPartsTo(layers, still, place.left, place.top)
            }
        }
    }

    private fun addPartsTo(
        layers: Layers,
        still: Layers.Still,
        left: Float,
        top: Float,
    ) {
        background?.let { background ->
            background.place(place())
            still.draw(left, top, background::draw)
        }
        var below = still
        var isCovered = false
        for (child in shownChildren) {
            // In a line nothing lies over anything else.
            if (isCovered && kind != "LinearLayout") {
                below = layers.stillPicture(place(left, top))
                isCovered = false
            }
            child.addTo(layers, below, attribute("clipChildren") != "false", left, top)
            isCovered = isCovered || child.hasMoving
        }
    }

    private fun movingLayer(
        moving: MovingDrawable,
        place: RectF,
    ): Layer {
        val round = checkNotNull(attribute("indeterminateDuration")).toDouble() / 1000
        val goesBack = attribute("indeterminateBehavior") == "cycle"
        val turned = Pose.turned(rotation.toDouble(), place.width / 2.0, place.height / 2.0)
        val movement =
            Movement(if (goesBack) 2 * round else round) { share ->
                val level = if (goesBack) 1 - abs(1 - 2 * share) else share
                (turned * moving.poseAt(level, place.width, place.height)).per(density.toDouble())
            }
        val picture = moving.picture
        val tile = picture.tileOrNull() ?: RectF(0f, 0f, place.width, place.height)
        // One color looks the same however large it is drawn.
        val drawn = if (picture.isOneColor) RectF(0f, 0f, 1f, 1f) else tile
        val bitmap = Bitmap.createBitmap(drawn.width.toInt(), drawn.height.toInt(), Bitmap.Config.ARGB_8888)
        picture.place(drawn)
        Canvas(bitmap).run { tinted(tint) { picture.draw(this) } }
        return Layer(place, density, alpha, picture = bitmap, tile = tile, movement = movement)
    }

    private fun animatedLayer(
        animation: Animation,
        round: String?,
    ): Layer {
        val time = checkNotNull(round).toDouble()
        val movement =
            Movement(time / 1000) { animation.poseAt(it * time, width, height).per(density.toDouble()) }
        val bitmap = Bitmap.createBitmap(ceil(width).toInt(), ceil(height).toInt(), Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap).apply { translate(-x, -y) })
        val place = RectF(x, y, x + bitmap.width, y + bitmap.height)
        return Layer(place, density, picture = bitmap, movement = movement)
    }

    private fun insideWidth() = width - paddingOf(Axis.X)

    private fun insideHeight() = height - paddingOf(Axis.Y)

    private fun drawText(canvas: Canvas) {
        if (text.isEmpty() || insideWidth() <= 0 || insideHeight() <= 0) return
        val line = shortened(textLine(insideWidth(), insideHeight()), insideWidth(), insideHeight())
        val top = Gravity.above(gravity, insideHeight() - line.ascent - line.descent)
        line.draw(
            canvas,
            paddingBefore(Axis.X) + Gravity.before(gravity, insideWidth() - line.width),
            paddingBefore(Axis.Y) + top + line.ascent,
            textColor,
        )
    }

    private fun drawImage(canvas: Canvas) {
        val image = image ?: return
        val wide = image.intrinsicWidth
        val high = image.intrinsicHeight
        val isStretched = attribute("scaleType") == "fitXY" || wide <= 0 || high <= 0
        var scaleX = insideWidth() / wide
        var scaleY = insideHeight() / high
        if (!isStretched) {
            val most = if (attribute("scaleType") == "centerInside") 1f else Float.MAX_VALUE
            scaleX = minOf(scaleX, scaleY, most)
            scaleY = scaleX
        }
        val shownWidth = if (isStretched) insideWidth() else wide * scaleX
        val shownHeight = if (isStretched) insideHeight() else high * scaleY
        val left = paddingBefore(Axis.X) + (insideWidth() - shownWidth) / 2
        val top = paddingBefore(Axis.Y) + (insideHeight() - shownHeight) / 2
        image.place(RectF(left, top, left + shownWidth, top + shownHeight))
        canvas.tinted(tint) { image.draw(canvas) }
    }

    /** Where clicks go, the topmost last. */
    fun clicks(
        left: Float = 0f,
        top: Float = 0f,
    ): List<Click> {
        if (!isShown) return emptyList()
        val x = left + x
        val y = top + y
        val own = click?.let { Click(it, description.orEmpty(), RectF(x, y, x + width, y + height)) }
        return listOfNotNull(own) + children.flatMap { it.clicks(x, y) }
    }

    /** What the views say, in the order in which a person reads them. */
    fun texts(): List<String> =
        if (!isShown) {
            emptyList()
        } else {
            listOfNotNull(description.takeIf { click == null } ?: text.toString().ifEmpty { null }) +
                children.flatMap { it.texts() }
        }

    private companion object {
        val KINDS =
            setOf(
                "LinearLayout",
                "FrameLayout",
                "RelativeLayout",
                "TextView",
                "ImageView",
                "ViewFlipper",
                "ProgressBar",
            )

        /** In pixels, large to measure finely. */
        const val MEASURED = 100f
    }
}

/** A place of a drawn widget to click on, in pixels. */
internal class Click(
    val action: String,
    val description: String,
    val place: RectF,
)
