package com.shamle.chemphotojournal.upload

import android.app.job.JobParameters
import android.app.job.JobService
import android.os.SystemClock
import androidx.annotation.RequiresApi
import com.shamle.chemphotojournal.data.drive.UploadEngine
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** User-initiated data transfer job (Android 14+) that drains the Drive upload queue. */
@RequiresApi(34)
@AndroidEntryPoint
class UploadJobService : JobService() {
    @Inject lateinit var engine: UploadEngine

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        UploadNotifications.ensureChannels(this)
        // Must be called promptly for user-initiated jobs.
        setNotification(params, UploadNotifications.ID_PROGRESS, UploadNotifications.progress(this, null), JOB_END_NOTIFICATION_POLICY_DETACH)
        work = scope.launch {
            var lastUpdate = 0L
            val summary = engine.run { p ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastUpdate >= 1_000 || p.percent == 0 || p.percent == 100) {
                    lastUpdate = now
                    scope.launch {
                        runCatching {
                            setNotification(params, UploadNotifications.ID_PROGRESS, UploadNotifications.progress(this@UploadJobService, p), JOB_END_NOTIFICATION_POLICY_DETACH)
                        }
                    }
                }
            }
            UploadNotifications.showResult(this@UploadJobService, summary)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        UploadNotifications.cancel(this, UploadNotifications.ID_PROGRESS)
        return false // interrupted uploads stay queued and resume on the next start
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
