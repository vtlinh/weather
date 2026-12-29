package vu.linh.weather

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.text.SpannableString
import android.text.Spanned
import android.text.style.TextAppearanceSpan

/** In dp. */
private const val ICON_BLUR = 1.5f

/** This text with the shadow of [style]. A span, because an app can't give a view of a widget a shadow while it runs. */
fun CharSequence.withShadow(
    context: Context,
    style: Int,
): CharSequence =
    SpannableString(this).apply {
        setSpan(TextAppearanceSpan(context, style), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

/** This icon on a shadow of the color [color], with a pixel for each [every] of the screen's in both directions. */
fun Icon.withShadow(
    context: Context,
    color: Int,
    every: Int = 1,
): Icon {
    val picture = checkNotNull(loadDrawable(context)).toBitmap(every)
    val blur = Paint()
    val density = context.resources.displayMetrics.density / every
    blur.maskFilter = BlurMaskFilter(ICON_BLUR * density, BlurMaskFilter.Blur.NORMAL)
    val corner = IntArray(2)
    val shadow = picture.extractAlpha(blur, corner)
    val shaded = Bitmap.createBitmap(picture.width, picture.height, Bitmap.Config.ARGB_8888)
    // Says how large it is meant to be. With another one than the picture's, the canvas would scale that.
    shaded.density = picture.density
    val canvas = Canvas(shaded)
    val paint = Paint()
    paint.color = context.getColor(color)
    canvas.drawBitmap(shadow, corner[0].toFloat(), corner[1].toFloat(), paint)
    canvas.drawBitmap(picture, 0f, 0f, null)
    // Otherwise Android copies small ones into the message to the launcher, which has room for only 1 MB.
    return Icon.createWithBitmap(shaded.asShared())
}

fun Drawable.toIcon(): Icon = Icon.createWithBitmap(toBitmap())

private fun Drawable.toBitmap(every: Int = 1): Bitmap {
    val bitmap = Bitmap.createBitmap(intrinsicWidth / every, intrinsicHeight / every, Bitmap.Config.ARGB_8888)
    bitmap.density /= every
    setBounds(0, 0, bitmap.width, bitmap.height)
    draw(Canvas(bitmap))
    return bitmap
}
