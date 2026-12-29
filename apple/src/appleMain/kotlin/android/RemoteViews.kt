@file:Suppress("PackageDirectoryMismatch")

package android.widget

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.view.View

/**
 * The views of one of the Android app's layouts, and how the app changes them. On Android the launcher shows them. Here
 * [ViewNode] lays them out and draws them.
 */
@Suppress("UNUSED_PARAMETER")
class RemoteViews(
    packageName: String,
    private val layout: Int,
) {
    /** Changes are kept until there is a [Context] to read the layout with. */
    private val changes = mutableListOf<(ViewNode, Context) -> Unit>()

    private fun change(
        id: Int,
        change: ViewNode.(Context) -> Unit,
    ) {
        changes += { root, context -> root.find(id)?.change(context) }
    }

    internal fun inflate(context: Context): ViewNode {
        val root = ViewNode(context.resources.layoutOf(layout), context.resources)
        changes.forEach { it(root, context) }
        return root
    }

    fun setTextViewText(
        id: Int,
        text: CharSequence,
    ) = change(id) { this.text = text }

    fun setViewVisibility(
        id: Int,
        visibility: Int,
    ) = change(id) { isShown = visibility == View.VISIBLE }

    fun setContentDescription(
        id: Int,
        text: CharSequence,
    ) = change(id) { description = text.toString() }

    fun setImageViewResource(
        id: Int,
        picture: Int,
    ) = change(id) { image = it.getDrawable(picture) }

    fun setImageViewBitmap(
        id: Int,
        bitmap: Bitmap,
    ) = setImageViewIcon(id, Icon.createWithBitmap(bitmap))

    fun setImageViewIcon(
        id: Int,
        icon: Icon,
    ) = change(id) { image = icon.loadDrawable(it) }

    fun setIcon(
        id: Int,
        method: String,
        byDay: Icon,
        byNight: Icon,
    ) = change(id) { image = (if (it.isNight) byNight else byDay).loadDrawable(it) }

    fun setInt(
        id: Int,
        method: String,
        value: Int,
    ) = change(id) { if (method == "setGravity") gravity = value else unknown(method) }

    fun setFloat(
        id: Int,
        method: String,
        value: Float,
    ) = change(id) {
        when (method) {
            "setWeightSum" -> weightSum = value
            "setAlpha" -> alpha = value
            "setRotation" -> rotation = value
            else -> unknown(method)
        }
    }

    fun setColorInt(
        id: Int,
        method: String,
        byDay: Int,
        byNight: Int,
    ) = change(id) {
        val color = if (it.isNight) byNight else byDay
        when (method) {
            "setTextColor" -> textColor = color
            "setColorFilter" -> tint = color
            else -> unknown(method)
        }
    }

    /** Only for the picture of what moves. */
    fun setColorStateList(
        id: Int,
        method: String,
        byDay: ColorStateList,
        byNight: ColorStateList,
    ) = change(id) { tint = (if (it.isNight) byNight else byDay).color }

    fun setDisplayedChild(
        id: Int,
        index: Int,
    ) = Unit

    fun removeAllViews(id: Int) = change(id) { children.clear() }

    fun addView(
        id: Int,
        views: RemoteViews,
    ) = change(id) { children += views.inflate(it) }

    fun addStableView(
        id: Int,
        views: RemoteViews,
        stableId: Int,
    ) = addView(id, views)

    /** What [action] a click on the view [id] stands for. */
    fun setClick(
        id: Int,
        action: String,
    ) = change(id) { click = action }

    private fun unknown(method: String): Nothing = error("$method isn't known here")
}

private val Context.isNight get() = resources.configuration.isNightModeActive
