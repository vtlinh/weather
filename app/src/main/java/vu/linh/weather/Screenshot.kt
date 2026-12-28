package vu.linh.weather

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.IOException

/** The server takes no larger ones. */
private const val MAX_BYTES = 400_000

/** A phone's screen is about 1080 pixels wide. With this many, small texts are still easy to read. */
private const val SHORTER_SIDE = 720

/** For a screenshot of a whole scrolled page. */
private const val LONGER_SIDE = 6000

private val QUALITIES = listOf(75, 50, 25)

/** A picture of the person's, small enough to store and still readable. Throws [IOException] when it can't be opened. */
fun ContentResolver.compressScreenshot(picture: Uri): ByteArray =
    compress(readPicture(picture, SHORTER_SIDE, LONGER_SIDE))

private fun compress(picture: Bitmap): ByteArray {
    for (quality in QUALITIES) {
        val bytes = ByteArrayOutputStream()
        picture.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, bytes)
        if (bytes.size() <= MAX_BYTES) return bytes.toByteArray()
    }
    return compress(Bitmap.createScaledBitmap(picture, picture.width / 2, picture.height / 2, true))
}

/** Scaled down so that its sides are no longer than these. Throws [IOException] when it can't be opened. */
fun ContentResolver.readPicture(
    picture: Uri,
    shorterSide: Int,
    longerSide: Int,
): Bitmap =
    try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(this, picture)) { decoder, info, _ ->
            val shorter = minOf(info.size.width, info.size.height)
            val longer = maxOf(info.size.width, info.size.height)
            val scale = minOf(1f, shorterSide / shorter.toFloat(), longerSide / longer.toFloat())
            decoder.setTargetSize(
                (info.size.width * scale).toInt().coerceAtLeast(1),
                (info.size.height * scale).toInt().coerceAtLeast(1),
            )
            // The other kind can't be compressed.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } catch (e: SecurityException) {
        // The app may open it only for as long as the app it came from allows.
        throw IOException(e)
    }
