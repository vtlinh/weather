package vu.linh.weather

import android.app.NotificationManager
import android.content.pm.PackageInfo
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

@RunWith(RobolectricTestRunner::class)
class UpdaterTest {
    private val context = RuntimeEnvironment.getApplication()
    private val packages = shadowOf(context.packageManager)
    private val installed = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
    private val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))
    private var downloads = 0

    @Test
    fun `downloads a newer build once and offers it`() {
        assertTrue(updater(newest = installed + 1).check())
        assertTrue(updater(newest = installed + 1).check())
        assertEquals("1.${installed + 1}", updater(newest = installed + 1).readyVersion)
        assertEquals(1, downloads)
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
    fun `never offers a build again that Android refused`() {
        val updater = updater(newest = installed + 1)
        updater.check()
        updater.refuseReady()
        assertTrue(updater.check())
        assertNull(updater.readyVersion)
        assertEquals(1, downloads)
        assertTrue(updater(newest = installed + 2).check())
        assertEquals(2, downloads)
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
    ) = Updater(context, { """{"versionCode":$newest,"versionName":"1.$newest"}""" }) { _, file ->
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
