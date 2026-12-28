package vu.linh.weather

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.os.Build
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant

/** A version of the app, with what it brought. [isNew] when the installed app is older. */
data class Release(
    val version: String,
    val notes: List<String>,
    val isNew: Boolean = false,
)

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

    /** What each version brought, newest first, up to the newest one that this app has heard of. */
    val releases: List<Release>
        get() {
            val upToThisApp =
                context.assets
                    .open("releases.json")
                    .bufferedReader()
                    .use { releasesIn(it.readText()) }
            val known = upToThisApp.map { it.version }.toSet()
            val published = releasesIn(preferences.getString(RELEASES, null) ?: "[]")
            // What was published last time this app looked can be older than the app itself.
            if (published.all { it.version in known }) return upToThisApp
            return published.map { it.copy(isNew = it.version !in known) }
        }

    /** Asks for the newest [releases], and keeps them. Blocking. False when it could not. */
    fun refreshReleases(): Boolean =
        try {
            getPublished()
            true
        } catch (_: IOException) {
            false
        } catch (_: JSONException) {
            false
        }

    private fun getPublished(): JSONObject {
        val published = JSONObject(get("$RELEASE/version.json"))
        preferences.edit().putString(RELEASES, published.optJSONArray("releases")?.toString()).apply()
        return published
    }

    private fun releasesIn(json: String): List<Release> {
        val releases = JSONArray(json)
        return List(releases.length()) {
            val release = releases.getJSONObject(it)
            val notes = release.getJSONArray("notes")
            Release(release.getString("version"), List(notes.length(), notes::getString))
        }
    }

    private val triedBuild: Long
        get() = preferences.getLong(TRIED_BUILD, 0)

    /** What Android said when it didn't install the update, until a new try or a newer update. */
    val failure: String?
        get() = preferences.getString(FAILURE, null)?.takeIf { triedBuild > installed.longVersionCode }

    /**
     * Looks for a newer build unless it did so within [atMostEvery], and downloads it. Blocking. False when
     * it could not find out or download. While the app is open, it shows the update itself and needs no notification.
     */
    fun check(
        atMostEvery: Duration = Duration.ZERO,
        notifies: Boolean = true,
    ): Boolean =
        synchronized(Updater::class.java) {
            val now = Instant.now()
            val lastCheck = Instant.ofEpochMilli(preferences.getLong("checked", 0))
            if (Duration.between(lastCheck, now).abs() < atMostEvery) return true
            try {
                val newest = getPublished().getLong("versionCode")
                if (newest > installed.longVersionCode && readBuild(apk)?.longVersionCode != newest) fetch(newest)
                if (newest != triedBuild) forgetFailure()
                preferences.edit().putLong("checked", now.toEpochMilli()).apply()
                val ready = readyVersion
                when {
                    ready == null -> forgetReady()

                    // The person already knows of one that failed.
                    notifies && failure == null -> notifyReady(ready)
                }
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
        val build = readBuild(apk) ?: throw IOException("No update to install")
        val installer = packages.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) params.setRequestUpdateOwnership(true)
        val id = installer.createSession(params)
        preferences
            .edit()
            .putLong(TRIED_BUILD, build.longVersionCode)
            .putInt(SESSION, id)
            .apply()
        // One that got stuck would otherwise stay around.
        installer.mySessions
            .map { it.sessionId }
            .filter { it != id }
            .forEach(installer::abandonSession)
        installer.openSession(id).use { session ->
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

    /**
     * Keeps the update on offer, because Android says the same of a phone that blocks an install as of a file that
     * can't be installed. When the file [isBroken], the next check downloads it again. Leaves out any [session] but the
     * last, because Android also reports the one that a new try replaces.
     */
    fun reportFailure(
        session: Int,
        reason: String,
        isBroken: Boolean,
    ) {
        if (session != preferences.getInt(SESSION, -1)) return
        if (isBroken) forgetReady()
        // Last, because it shows on the screen what is on offer now.
        preferences.edit().putString(FAILURE, reason).apply()
    }

    fun forgetFailure() = preferences.edit().remove(FAILURE).apply()

    /** Calls [show] on the main thread whenever [failure] changes, for as long as the returned listener is kept. */
    fun onFailure(show: (String?) -> Unit): SharedPreferences.OnSharedPreferenceChangeListener {
        val listener =
            SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == FAILURE) show(failure)
            }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        return listener
    }

    private fun forgetReady() {
        apk.delete()
        Notice.UPDATES.cancel(context)
    }

    private fun notifyReady(version: String) {
        val news = releases.filter { it.isNew }.flatMap { it.notes }.distinct()
        Notice.UPDATES.show(
            context,
            title = context.getString(R.string.update_ready, version),
            text = context.getString(R.string.tap_to_install),
            details = news.takeIf { it.isNotEmpty() }?.joinToString("\n") { "• $it" },
        )
    }

    private companion object {
        const val RELEASES = "releases"
        const val FAILURE = "failure"
        const val TRIED_BUILD = "tried"
        const val SESSION = "session"

        /** CI replaces both files with every build of main. */
        const val RELEASE = "https://github.com/vtlinh/weather/releases/download/android-latest"
    }
}
