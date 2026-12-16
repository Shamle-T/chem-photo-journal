package com.shamle.chemphotojournal.upload

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import com.shamle.chemphotojournal.data.drive.UploadEngine
import com.shamle.chemphotojournal.data.repo.UploadRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Starts background processing of the upload queue. Call only from a user action while the app is
 * visible: Android 14+ runs a user-initiated data transfer job, Android 10–13 a dataSync
 * foreground service.
 */
@Singleton
class UploadScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engine: UploadEngine,
    private val uploads: UploadRepository,
) {
    companion object { const val JOB_ID = 51_001 }

    suspend fun start() {
        if (engine.claimRunningBatch()) return // the running batch will pick the new uploads up
        UploadNotifications.ensureChannels(context)
        if (Build.VERSION.SDK_INT >= 34 && scheduleUserInitiatedJob(uploads.queuedBytes())) return
        ContextCompat.startForegroundService(context, Intent(context, UploadForegroundService::class.java))
    }

    private fun scheduleUserInitiatedJob(bytes: Long): Boolean {
        if (Build.VERSION.SDK_INT < 34) return false
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return false
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, UploadJobService::class.java))
            .setUserInitiated(true)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setEstimatedNetworkBytes(JobInfo.NETWORK_BYTES_UNKNOWN, if (bytes > 0) bytes else JobInfo.NETWORK_BYTES_UNKNOWN)
            .build()
        return try {
            scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS
        } catch (_: RuntimeException) {
            false
        }
    }
}
