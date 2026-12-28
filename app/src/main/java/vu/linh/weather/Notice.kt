package vu.linh.weather

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.Duration

/**
 * What the app sends notifications about, each a kind that the person can turn off in the phone's settings. There is
 * at most one notification of each.
 */
enum class Notice(
    private val label: Int,
    private val icon: Int,
    private val isUrgent: Boolean = false,
) {
    /** The first has always had the id 1 and the channel "updates". */
    UPDATES(R.string.updates, R.drawable.weather_partly_cloudy_day),
    RAIN(R.string.rain_notices, R.drawable.weather_rain, isUrgent = true),
    WARNINGS(R.string.warnings, R.drawable.warning, isUrgent = true),
    ;

    private val id = ordinal + 1
    private val channel = name.lowercase()

    /**
     * False, and shows nothing, when the person doesn't allow notifications. It goes away by itself after [lasts]. The
     * [details] take the place of the [text] once the person opens it up.
     */
    fun show(
        context: Context,
        title: String,
        text: String,
        details: String? = null,
        lasts: Duration? = null,
        onTap: PendingIntent = openApp(context),
    ): Boolean {
        val importance = if (isUrgent) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT
        val notifications = context.getSystemService(NotificationManager::class.java)
        notifications.createNotificationChannel(NotificationChannel(channel, context.getString(label), importance))
        val builder =
            Notification
                .Builder(context, channel)
                .setSmallIcon(icon)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(onTap)
                // The same news again makes no sound. Other news does, because it comes after a cancel.
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
        if (details != null) builder.setStyle(Notification.BigTextStyle().bigText(details))
        if (lasts != null) builder.setTimeoutAfter(lasts.toMillis())
        notifications.notify(id, builder.build())
        return notifications.areNotificationsEnabled()
    }

    fun cancel(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(id)
}

fun openApp(context: Context): PendingIntent =
    PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
