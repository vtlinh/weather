package vu.linh.weather

import android.content.Context
import android.os.PowerManager
import android.provider.Settings

/**
 * Not in battery saver, nor for someone who turned off all movement on the phone. Android tells a widget of neither, so a
 * change counts from the next time the widget is drawn, which is within the hour.
 */
fun mayMove(context: Context): Boolean {
    val speed = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
    return speed > 0 && !context.getSystemService(PowerManager::class.java).isPowerSaveMode
}
