@file:Suppress("PackageDirectoryMismatch")

package android.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.view.animation.Movement
import platform.Foundation.NSData
import vu.linh.weather.toPng
import kotlin.math.ceil
import kotlin.math.floor

/** A picture that moves or stays, or some of them together. Lengths are in dp, counted from the layer around it. */
class Layer private constructor(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val opacity: Double,
    val cornerRadius: Double,
    /** Whether nothing shows outside of it. */
    val isCut: Boolean,
    /** In PNG format, as large as the tile. It is there again and again until the layer is full. */
    val png: NSData?,
    val tileWidth: Double,
    val tileHeight: Double,
    val movement: Movement?,
    /** Over its own picture, from back to front. */
    val layers: List<Layer>,
) {
    /** In pixels, of which a dp has [density]. */
    internal constructor(
        place: RectF,
        density: Float,
        opacity: Float = 1f,
        cornerRadius: Float = 0f,
        isCut: Boolean = false,
        picture: Bitmap? = null,
        tile: RectF = place,
        movement: Movement? = null,
        layers: List<Layer> = emptyList(),
    ) : this(
        place.left.toDouble() / density,
        place.top.toDouble() / density,
        place.width.toDouble() / density,
        place.height.toDouble() / density,
        opacity.toDouble(),
        cornerRadius.toDouble() / density,
        isCut,
        picture?.toPng(),
        tile.width.toDouble() / density,
        tile.height.toDouble() / density,
        movement,
        layers,
    )
}

/** Collects layers from back to front. */
internal class Layers(
    private val density: Float,
) {
    private val all = mutableListOf<() -> Layer?>()

    fun add(layer: Layer) {
        all += { layer }
    }

    /** A picture for what stays, over all that is there so far. It is as large as [place] and a little around it. */
    fun stillPicture(place: RectF) = Still(place).also { all += it::toLayer }

    fun toList(): List<Layer> = all.mapNotNull { it() }

    inner class Still(
        place: RectF,
    ) {
        private val margin = MARGIN * density
        private val left = floor(place.left - margin)
        private val top = floor(place.top - margin)
        private val bitmap =
            lazy {
                val width = ceil(place.right + margin - left).toInt()
                val height = ceil(place.bottom + margin - top).toInt()
                Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            }

        /** What [draw] draws, moved by [x] and [y]. */
        fun draw(
            x: Float,
            y: Float,
            draw: (Canvas) -> Unit,
        ) = Canvas(bitmap.value).run {
            saved {
                translate(x - left, y - top)
                draw(this)
            }
        }

        /** Null when nothing was drawn. */
        fun toLayer(): Layer? {
            if (!bitmap.isInitialized()) return null
            val picture = bitmap.value
            return Layer(RectF(left, top, left + picture.width, top + picture.height), density, picture = picture)
        }
    }

    private companion object {
        /** In dp, for shadows, which reach out of their views. */
        const val MARGIN = 8
    }
}
