package vu.linh.weather

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.io.IOException
import java.time.Duration

private fun lastSession(context: Context) =
    context.packageManager.packageInstaller.mySessions
        .maxOf { it.sessionId }

/** What [UpdateReceiver] hears after an install. */
fun androidAnswers(
    context: Context,
    status: Int,
    reason: String?,
    session: Int = lastSession(context),
) = UpdateReceiver().onReceive(
    context,
    Intent()
        .putExtra(PackageInstaller.EXTRA_STATUS, status)
        .putExtra(PackageInstaller.EXTRA_STATUS_MESSAGE, reason)
        .putExtra(PackageInstaller.EXTRA_SESSION_ID, session),
)

/** The version.json of a build that lists the [newer] versions besides those of the installed app. */
fun versionJson(
    context: Context,
    build: Long,
    newer: List<Release>,
): String {
    val installed =
        JSONArray(
            context.assets
                .open("releases.json")
                .bufferedReader()
                .use { it.readText() },
        )
    val releases =
        newer.map { JSONObject(mapOf("version" to it.version, "notes" to it.notes)) } +
            List(installed.length(), installed::getJSONObject)
    return JSONObject(mapOf("versionCode" to build, "releases" to releases)).toString()
}

@RunWith(RobolectricTestRunner::class)
class UpdaterTest {
    private val context = RuntimeEnvironment.getApplication()
    private val packages = shadowOf(context.packageManager)
    private val installed = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
    private val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))
    private var downloads = 0

    @Test
    fun `downloads a newer build once and offers it`() {
        assertTrue(updater(newest = installed + 1).check(notifies = false))
        assertEquals("the open app shows it", 0, notifications.size())
        assertTrue(updater(newest = installed + 1).check())
        assertEquals("1.${installed + 1}", updater(newest = installed + 1).readyVersion)
        assertEquals(1, downloads)
        assertEquals(1, notifications.size())
    }

    @Test
    fun `lists what every version brought, and tells of the newer ones`() {
        val newer =
            listOf(
                Release("1.1002", listOf("See the wind", "Minor bug fixes")),
                Release("1.1001", listOf("Minor bug fixes")),
            )
        val updater = updater(newest = installed + 1, newer = newer)
        updater.check()
        assertEquals(newer.map { it.copy(isNew = true) }, updater.releases.take(2))
        assertEquals("the first version", "1.7", updater.releases.last().version)
        assertFalse(updater.releases.drop(2).any { it.isNew })
        val details =
            notifications.allNotifications
                .single()
                .extras
                .getCharSequence(Notification.EXTRA_BIG_TEXT)
        assertEquals("• See the wind\n• Minor bug fixes", details.toString())
    }

    @Test
    fun `lists the versions up to this one while there is no update`() {
        val updater = updater(newest = installed)
        updater.check()
        assertEquals(updater.installedVersion, updater.releases.first().version)
        assertTrue(updater.releases.any { it.version == "1.149" && it.notes == listOf("Minor bug fixes") })
        assertFalse(updater.releases.any { it.isNew || it.notes.isEmpty() })
    }

    @Test
    fun `lists the newest version before its update is downloaded, and later offline`() {
        val newer = listOf(Release("1.1001", listOf("See the wind")))
        assertTrue(updater(newest = installed + 1, newer = newer).refreshReleases())
        val offline = Updater(context, { throw IOException("offline") })
        assertFalse(offline.refreshReleases())
        assertEquals(newer.first().copy(isNew = true), offline.releases.first())
        assertNull(offline.readyVersion)
        assertEquals(0, downloads)
    }

    @Test
    fun `updates to a build that doesn't say what changed`() {
        val silent = updater(newest = installed + 1, versionJson = """{"versionCode":${installed + 1}}""")
        assertTrue(silent.check())
        assertEquals("1.${installed + 1}", silent.readyVersion)
        assertFalse(silent.releases.any { it.isNew })
        assertEquals(1, notifications.size())
    }

    @Test
    fun `leaves the installed build alone`() {
        assertTrue(updater(newest = installed).check())
        assertNull(updater(newest = installed).readyVersion)
        assertEquals(0, downloads)
        assertEquals(0, notifications.size())
    }

    @Test
    fun `offers nothing when the download is not the build it looked for`() {
        assertFalse(updater(newest = installed + 2, downloaded = installed + 1).check())
        assertFalse(Updater(context, { throw IOException("offline") }).check())
        assertNull(updater(newest = installed + 2).readyVersion)
    }

    @Test
    fun `keeps offering a build that the phone did not install`() {
        val updater = updater(newest = installed + 1)
        updater.check()
        updater.install()
        androidAnswers(context, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, "INSTALL_FAILED_USER_RESTRICTED")
        assertEquals("INSTALL_FAILED_USER_RESTRICTED", updater.failure)
        assertTrue(updater.check())
        assertEquals("1.${installed + 1}", updater.readyVersion)
        assertEquals(1, downloads)
        androidAnswers(
            context,
            PackageInstaller.STATUS_FAILURE_ABORTED,
            "INSTALL_FAILED_ABORTED: User rejected permissions",
        )
        assertEquals("INSTALL_FAILED_ABORTED: User rejected permissions", updater.failure)
        assertEquals("1.${installed + 1}", updater.readyVersion)
    }

    @Test
    fun `downloads a broken file again`() {
        val updater = updater(newest = installed + 1)
        updater.check()
        updater.install()
        androidAnswers(context, PackageInstaller.STATUS_FAILURE_INVALID, null)
        assertEquals("status ${PackageInstaller.STATUS_FAILURE_INVALID}", updater.failure)
        assertNull(updater.readyVersion)
        assertTrue(updater.check())
        assertEquals("1.${installed + 1}", updater.readyVersion)
        assertEquals(2, downloads)
    }

    @Test
    fun `ignores the end of a try that a new one replaced`() {
        val updater = updater(newest = installed + 1)
        updater.check()
        updater.install()
        val replaced = lastSession(context)
        updater.install()
        androidAnswers(context, PackageInstaller.STATUS_FAILURE_ABORTED, "Session was abandoned", replaced)
        assertNull(updater.failure)
    }

    @Test
    fun `sends no notification again for a build that failed, but does for the next`() {
        val updater = updater(newest = installed + 1)
        updater.check()
        updater.install()
        androidAnswers(context, PackageInstaller.STATUS_FAILURE_ABORTED, "INSTALL_FAILED_ABORTED")
        Notice.UPDATES.cancel(context)
        updater.check()
        assertEquals(0, notifications.size())
        assertFalse(updater(newest = installed + 2, downloaded = installed + 1).check())
        assertEquals("still on offer", "INSTALL_FAILED_ABORTED", updater.failure)
        val next = updater(newest = installed + 2)
        next.check()
        assertNull(next.failure)
        assertEquals("1.${installed + 2}", next.readyVersion)
        assertEquals(1, notifications.size())
    }

    @Test
    fun `hides a failure once that version is installed`() {
        val updater = updater(newest = installed + 1)
        updater.check()
        updater.install()
        androidAnswers(context, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE, "INSTALL_FAILED_USER_RESTRICTED")
        packages.getInternalMutablePackageInfo(context.packageName).longVersionCode = installed + 1
        assertNull(updater.failure)
    }

    @Test
    fun `does not ask again too soon`() {
        updater(newest = installed).check()
        val offline = Updater(context, { throw IOException("asked") })
        assertTrue(offline.check(atMostEvery = Duration.ofHours(6)))
        assertFalse(offline.check())
    }

    private fun updater(
        newest: Long,
        downloaded: Long = newest,
        newer: List<Release> = emptyList(),
        versionJson: String = versionJson(context, newest, newer),
    ) = Updater(context, { versionJson }) { _, file ->
        downloads++
        file.writeText("build $downloaded")
        // Android reads the build from the file, which Robolectric has to be told.
        for (path in listOf(file.path, File(context.cacheDir, "update.apk").path)) {
            val build = PackageInfo()
            build.packageName = context.packageName
            build.longVersionCode = downloaded
            build.versionName = "1.$downloaded"
            packages.setPackageArchiveInfo(path, build)
        }
    }
}
