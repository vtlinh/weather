package vu.linh.weather

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller

/** Hears from Android how an install that [Updater] started is going. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                intent.parcelable<Intent>(Intent.EXTRA_INTENT)?.let {
                    context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                Unit
            }

            // Also when it was aborted: the person said no, or the phone's check of apps did.
            else -> {
                val reason = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"
                Updater(context).reportFailure(
                    session = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1),
                    reason,
                    isBroken = status == PackageInstaller.STATUS_FAILURE_INVALID,
                )
            }
        }
    }
}
