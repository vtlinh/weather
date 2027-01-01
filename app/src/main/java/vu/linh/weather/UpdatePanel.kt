package vu.linh.weather

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Typeface
import android.net.Uri
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
import android.text.style.BulletSpan
import android.text.style.StyleSpan
import android.view.View
import android.widget.TextView
import java.io.IOException
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/** Where the app's [screen] says which version it is, offers a newer one, and shows what each brought. */
class UpdatePanel(
    private val screen: Activity,
    private val updater: Updater,
    private val background: Executor,
) {
    /** One at a time, because a download and an install use the same file. */
    private val updates = Executors.newSingleThreadExecutor()
    private val status = screen.findViewById<TextView>(R.id.update_status)

    /** Held here, because Android itself only holds it weakly. */
    private var failures: SharedPreferences.OnSharedPreferenceChangeListener? = null

    fun start() {
        screen.findViewById<View>(R.id.update).setOnClickListener {
            if (updater.readyVersion == null) showReleaseNotes() else install()
        }
        screen.findViewById<View>(R.id.release_notes).setOnClickListener { showReleaseNotes() }
        showFailure(updater.failure)
        failures =
            updater.onFailure {
                show()
                showFailure(it)
            }
    }

    /** Shows what is known, and then whether there is a newer version. */
    fun check() {
        show()
        screen.runThenShow(updates, { updater.check(notifies = false) }) { show() }
    }

    fun stop() = updates.shutdown()

    private fun show() {
        val ready = updater.readyVersion
        val title = screen.findViewById<TextView>(R.id.update_title)
        val action = screen.findViewById<TextView>(R.id.update_action)
        if (ready == null) {
            title.text = screen.getString(R.string.version, updater.installedVersion)
        } else {
            title.setText(R.string.update_available)
            action.text = screen.getString(R.string.install_update, ready)
        }
        action.isVisible = ready != null
    }

    /** At once with what is known, and then with the newest version if it can be reached. */
    private fun showReleaseNotes() {
        val known = updater.releases
        val dialog =
            AlertDialog
                .Builder(screen)
                // As plain text, without the link's underline.
                .setTitle(screen.getString(R.string.release_notes))
                .setMessage(textOf(known))
                .setPositiveButton(R.string.close, null)
                .show()
        // Not after the updates, which can be busy with a download.
        screen.runThenShow(background, updater::refreshReleases) {
            val newest = updater.releases
            // The person may have scrolled, which a new text undoes.
            if (newest != known) dialog.setMessage(textOf(newest))
        }
    }

    private fun textOf(releases: List<Release>): CharSequence {
        val text = SpannableStringBuilder()
        val gap = screen.px(8)
        for (release in releases) {
            if (text.isNotEmpty()) text.append("\n\n")
            val heading = if (release.isNew) R.string.new_version else R.string.version
            text.append(screen.getString(heading, release.version), StyleSpan(Typeface.BOLD), SPAN_EXCLUSIVE_EXCLUSIVE)
            for (note in release.notes) {
                text.append("\n")
                text.append(note, BulletSpan(gap), SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return text
    }

    private fun showFailure(reason: String?) =
        status.show(reason?.let { screen.getString(R.string.update_failed_because, it) })

    private fun install() {
        if (!screen.packageManager.canRequestPackageInstalls()) {
            status.say(R.string.allow_install)
            screen.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${screen.packageName}")),
            )
            return
        }
        // First, because it also empties the status.
        updater.forgetFailure()
        status.say(R.string.installing_update)
        val work = {
            try {
                updater.install()
                true
            } catch (_: IOException) {
                false
            } catch (_: SecurityException) {
                // The person can take the permission back at any moment.
                false
            }
        }
        screen.runThenShow(updates, work) { started -> if (!started) status.say(R.string.update_failed) }
    }
}
