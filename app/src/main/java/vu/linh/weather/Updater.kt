package vu.linh.weather

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant

/**
 * Updates the app from its own GitHub release. A newer build is downloaded as soon as it is found, and
 * installed only when the person says so. After the first update installed this way, Android no longer
 * asks to confirm the next ones.
 */
class Updater(
    private val context: Context,
    private val get: (String) -> String = ::httpGet,
    private val download: (String, File) -> Unit = ::httpDownload,
) {
    private val preferences = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val packages = context.packageManager
    private val apk = File(context.cacheDir, "update.apk")

    private val installed: PackageInfo
        get() = packages.getPackageInfo(context.packageName, 0)

    val installedVersion: String
        get() = installed.versionName.orEmpty()

    /** The version that is downloaded and ready to install, if any. */
    val readyVersion: String?
        get() = readBuild(apk)?.takeIf { it.longVersionCode > installed.longVersionCode }?.versionName

    /**
     * Looks for a newer build unless it did so within [atMostEvery], and downloads it. Blocking. False when
     * it could not find out or download.
     */
    fun check(atMostEvery: Duration = Duration.ZERO): Boolean =
        synchronized(Updater::class.java) {
            val now = Instant.now()
            val lastCheck = Instant.ofEpochMilli(preferences.getLong("checked", 0))
            if (Duration.between(lastCheck, now).abs() < atMostEvery) return true
            try {
                val newest = JSONObject(get("$RELEASE/version.json")).getLong("versionCode")
                val isWanted = newest > installed.longVersionCode && newest != preferences.getLong("refused", 0)
                if (isWanted && readBuild(apk)?.longVersionCode != newest) fetch(newest)
                preferences.edit().putLong("checked", now.toEpochMilli()).apply()
                val ready = readyVersion
                if (ready == null) forgetReady() else notifyReady(ready)
                true
            } catch (_: IOException) {
                false
            } catch (_: JSONException) {
                false
            }
        }

    /** Under another name until it is whole, so that a broken download never counts as ready. */
    private fun fetch(versionCode: Long) {
        val part = File(context.cacheDir, "update.part")
        try {
            download("$RELEASE/weather.apk", part)
            if (readBuild(part)?.longVersionCode != versionCode) throw IOException("Not build $versionCode")
            if (!part.renameTo(apk)) throw IOException("Could not keep the update")
        } finally {
            part.delete()
        }
    }

    /** Null for a file that is missing, broken or another app. */
    private fun readBuild(file: File): PackageInfo? =
        file
            .takeIf(File::exists)
            ?.let { packages.getPackageArchiveInfo(it.path, 0) }
            ?.takeIf { it.packageName == context.packageName }

    /** Blocking. Android stops the app when it installs; [UpdateReceiver] hears of anything else. */
    @Throws(IOException::class)
    fun install() {
        val installer = packages.packageInstaller
        // One that got stuck would otherwise stay around.
        installer.mySessions.forEach { installer.abandonSession(it.sessionId) }
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) params.setRequestUpdateOwnership(true)
        installer.openSession(installer.createSession(params)).use { session ->
            session.openWrite("weather.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val result =
                PendingIntent.getBroadcast(
                    context,
                    0,
                    Intent(context, UpdateReceiver::class.java),
                    // Mutable, because Android adds the result.
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
            session.commit(result.intentSender)
        }
    }

    /** Never offers this build again: Android would refuse the same file every time. */
    fun refuseReady() {
        readBuild(apk)?.let { preferences.edit().putLong("refused", it.longVersionCode).apply() }
        forgetReady()
    }

    private fun forgetReady() {
        apk.delete()
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
    }

    /** Shows nothing when the person doesn't allow notifications; the app's screen offers the update too. */
    private fun notifyReady(version: String) {
        val notifications = context.getSystemService(NotificationManager::class.java)
        val name = context.getString(R.string.updates)
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, name, NotificationManager.IMPORTANCE_DEFAULT),
        )
        val openApp =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        notifications.notify(
            NOTIFICATION,
            Notification
                .Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.weather_partly_cloudy_day)
                .setContentTitle(context.getString(R.string.update_ready, version))
                .setContentText(context.getText(R.string.tap_to_install))
                .setContentIntent(openApp)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .build(),
        )
    }

    private companion object {
        /** CI replaces both files with every build of main. */
        const val RELEASE = "https://github.com/vtlinh/weather/releases/download/android-latest"
        const val CHANNEL = "updates"
        const val NOTIFICATION = 1
    }
}
