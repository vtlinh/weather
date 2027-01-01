package vu.linh.weather

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.ViewFlipper
import java.io.File

/** Gives it this size, in dp. */
fun View.layOut(
    width: Float,
    height: Float,
) {
    val density = resources.displayMetrics.density

    fun exactly(dp: Float) = View.MeasureSpec.makeMeasureSpec((dp * density).toInt(), View.MeasureSpec.EXACTLY)
    measure(exactly(width), exactly(height))
    layout(0, 0, measuredWidth, measuredHeight)
}

/** Saves a laid-out view as `<name>.png`, which CI uploads with the build. */
fun View.saveScreenshot(name: String): Bitmap {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    draw(Canvas(bitmap))
    val folder = File(System.getProperty("screenshots.dir")!!).apply { mkdirs() }
    File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return bitmap
}

/** What moves in it by itself. */
fun View.movements(): List<ViewFlipper> =
    when (this) {
        is ViewFlipper -> listOf(this)
        is ViewGroup -> (0 until childCount).flatMap { getChildAt(it).movements() }
        else -> emptyList()
    }

fun View.descendants(): List<View> =
    if (this is ViewGroup) {
        (0 until childCount).flatMap { getChildAt(it).descendants() }
    } else {
        listOf(this)
    }
