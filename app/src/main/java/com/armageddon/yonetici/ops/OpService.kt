package com.armageddon.yonetici.ops

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.armageddon.yonetici.App
import com.armageddon.yonetici.MainActivity
import com.armageddon.yonetici.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Kopyalama gibi işlemler, uygulamadan çıkılsa da bitsin diye ön plan servisi. */
class OpService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val loc get() = (application as App).loc
    private var job: kotlinx.coroutines.Job? = null
    override fun onBind(intent: Intent?): IBinder? = null

    private fun note(s: OpState?) = NotificationCompat.Builder(this, "ops")
        .setSmallIcon(R.drawable.ic_stat).setOngoing(true).setOnlyAlertOnce(true)
        .setContentTitle(loc.getString(s?.title ?: R.string.op_working)).setContentText(s?.name.orEmpty())
        .setProgress(100, ((s?.fraction ?: 0f) * 100).toInt(), (s?.total ?: 0L) == 0L)
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        .addAction(0, loc.getString(R.string.cancel), PendingIntent.getService(this, 1, Intent(this, OpService::class.java).setAction("cancel"), PendingIntent.FLAG_IMMUTABLE))
        .build()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ops = (application as App).ops
        val nm = getSystemService(NotificationManager::class.java)
        if (android.os.Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("ops", loc.getString(R.string.channel_ops), NotificationManager.IMPORTANCE_LOW))
        ServiceCompat.startForeground(this, 1, note(ops.state.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (intent?.action == "cancel") ops.cancel()
        if (job == null) job = scope.launch {
            var idle = 0
            while (idle < 2) {
                val s = ops.state.value
                if (s == null) idle++ else { idle = 0; nm.notify(1, note(s)) }
                delay(500)
            }
            ServiceCompat.stopForeground(this@OpService, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
