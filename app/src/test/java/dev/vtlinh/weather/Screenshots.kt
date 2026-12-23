package dev.vtlinh.weather

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import java.io.File

/** Saves a laid-out view as `<name>.png`, which CI uploads with the build. */
fun View.saveScreenshot(name: String) {
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    draw(Canvas(bitmap))
    val folder = File(System.getProperty("screenshots.dir")!!).apply { mkdirs() }
    File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
}
