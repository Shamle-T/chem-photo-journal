package com.shamle.chemphotojournal.upload

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.ServiceCompat
import com.shamle.chemphotojournal.data.drive.UploadEngine
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Android 10–13 fallback: a dataSync foreground service that drains the Drive upload queue. */
@AndroidEntryPoint
class UploadForegroundService : Service() {
    @Inject lateinit var engine: UploadEngine

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var work: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        UploadNotifications.ensureChannels(this)
        ServiceCompat.startForeground(
            this, UploadNotifications.ID_PROGRESS, UploadNotifications.progress(this, null),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )
        if (work?.isActive == true) return START_NOT_STICKY
        work = scope.launch {
            var lastUpdate = 0L
            val summary = engine.run { p ->
                val now = SystemClock.elapsedRealtime()
                if (now - lastUpdate >= 1_000 || p.percent == 0 || p.percent == 100) {
                    lastUpdate = now
                    UploadNotifications.post(this@UploadForegroundService, UploadNotifications.ID_PROGRESS, UploadNotifications.progress(this@UploadForegroundService, p))
                }
            }
            ServiceCompat.stopForeground(this@UploadForegroundService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            UploadNotifications.showResult(this@UploadForegroundService, summary)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
