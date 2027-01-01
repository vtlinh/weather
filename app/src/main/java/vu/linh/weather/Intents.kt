package vu.linh.weather

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Parcelable

/** What a tap does that opens the app. */
fun openApp(context: Context): PendingIntent = open(context, Intent(context, MainActivity::class.java))

/** What a tap does that opens what [intent] is for. */
fun open(
    context: Context,
    intent: Intent,
): PendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)

/** With what Android calls the receiver [T]. Mutable, because Android adds what it has to say. */
inline fun <reified T : BroadcastReceiver> callTo(context: Context): PendingIntent =
    PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, T::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

/** What Android put in this intent under [name]. */
inline fun <reified T : Parcelable> Intent.parcelable(name: String): T? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        getParcelableExtra(name, T::class.java)
    } else {
        @Suppress("DEPRECATION")
        getParcelableExtra(name)
    }
