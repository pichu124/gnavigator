package io.github.pichu124.gnavigator.update

import android.app.job.JobParameters
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Mỗi ngày một lần, lúc máy nghỉ và có Wi-Fi. */
class UpdateJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Updater.inBackground(this) { jobFinished(params, false) }
        return true
    }

    override fun onStopJob(params: JobParameters) = false
}

/** Kết quả cài từ Android, và báo khi bản mới đã thay bản cũ. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            RESULT -> Updater.onInstallResult(context, intent)
            Intent.ACTION_MY_PACKAGE_REPLACED -> Updater.onReplaced(context)
        }
    }

    companion object {
        const val RESULT = "io.github.pichu124.gnavigator.INSTALL_RESULT"
    }
}
