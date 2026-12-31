package io.github.pichu124.gnavigator

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

/** 15 phút một lần: Android đôi khi ngắt phần đọc thông báo Google Maps (sau khi cập nhật app, lúc thiếu bộ nhớ) mà không tự nối lại. */
class ListenerJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        NavListener.reconnect(this)
        DriveService.checkCut(this)
        return false
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        private const val ID = 4102

        fun schedule(c: Context) {
            val js = c.getSystemService(JobScheduler::class.java)
            if (js.getPendingJob(ID) != null) return
            js.schedule(JobInfo.Builder(ID, ComponentName(c, ListenerJob::class.java)).setPeriodic(15 * 60 * 1000L).setPersisted(true).build())
        }
    }
}
