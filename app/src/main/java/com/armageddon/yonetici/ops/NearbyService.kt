package com.armageddon.yonetici.ops

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaScannerConnection
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.armageddon.yonetici.App
import com.armageddon.yonetici.MainActivity
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.formatSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

class AppHost(private val app: App) : NearbyHost {
    override val name get() = app.prefs.value.nearName.ifBlank { defaultName(app) }
    override val model = if (Build.MODEL.startsWith(Build.MANUFACTURER, true)) Build.MODEL else Build.MANUFACTURER.replaceFirstChar { it.uppercase(Locale.ROOT) } + " " + Build.MODEL
    override val type get() = if (app.looksLikeTv) "tv" else "mobile"
    override fun dest() = app.prefs.value.nearDir.ifEmpty { null }?.let { File(it) }?.takeIf { it.isDirectory || it.parentFile?.isDirectory == true } ?: File(Environment.getExternalStorageDirectory(), "Download")
    override fun trusted(id: String) = app.prefs.value.trusted.any { it.substringBefore('|').equals(id, true) }
    private var lock: WifiManager.MulticastLock? = null
    override fun radio(on: Boolean) { runCatching {
        if (on) lock = (app.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.createMulticastLock("yakin")?.apply { setReferenceCounted(false); acquire() }
        else { lock?.release(); lock = null }
    } }
    override fun arrived(from: String, paths: List<String>) { MediaScannerConnection.scanFile(app, paths.toTypedArray(), null, null); app.ops.version.value++; if (!app.front) NearbyService.got(app, from, paths.size) }
    override fun usb(root: String) { app.ops.usb.value = UsbRequest(root) {} }
    companion object {
        fun defaultName(c: Context): String = (if (Build.VERSION.SDK_INT >= 25) runCatching { Settings.Global.getString(c.contentResolver, "device_name") }.getOrNull() else null)?.takeIf { it.isNotBlank() } ?: Build.MODEL
    }
}

/** Aktarım sürerken ya da "her zaman açık" seçiliyken uygulamayı ayakta tutar ve bildirimi gösterir. */
class NearbyService : Service() {
    private val app get() = application as App
    private val loc get() = app.loc
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var wake: PowerManager.WakeLock? = null
    private var started = false
    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        channels(app)
        runCatching { ServiceCompat.startForeground(this, ID, note(), if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0) }.onFailure { stopSelf(); return START_NOT_STICKY }
        val n = app.nearby
        when (i?.action) { YES -> n.ask.value?.let { n.reply(it, true) }; NO -> n.ask.value?.let { n.reply(it, false) }; STOP -> n.jobs.value.filter { it.step.live }.forEach { n.cancel(it.id) }; OFF -> app.prefs.update { it.copy(nearAlways = false) } }
        if (!started) {
            started = true
            val nm = getSystemService(NotificationManager::class.java)
            scope.launch {
                combine(n.jobs, app.prefs.state.map { it.nearAlways }.distinctUntilChanged()) { j, on -> j.any { it.step.live } to on }.conflate().collect { (live, on) ->
                    if (on) hold() else release()
                    awake(live)
                    if (!live && !on) { ServiceCompat.stopForeground(this@NearbyService, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() } else nm.notify(ID, note())
                    delay(400) // Android sık yenilenen bildirimleri atlar.
                }
            }
        }
        return if (app.prefs.value.nearAlways) START_STICKY else START_NOT_STICKY
    }
    private var held = false
    private fun hold() { if (!held) { held = true; Thread { runCatching { app.nearby.hold("hep") } }.start() } }
    private fun release() { if (held) { held = false; Thread { app.nearby.release("hep") }.start() } }
    private fun awake(on: Boolean) { runCatching {
        if (on && wake == null) wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "armageddon:yakin").apply { acquire(6 * 3_600_000L) }
        else if (!on) { wake?.let { if (it.isHeld) it.release() }; wake = null }
    } }
    override fun onDestroy() { release(); awake(false); scope.cancel(); super.onDestroy() }

    private fun act(a: String) = act(this, a)
    private fun note(): Notification {
        val j = app.nearby.jobs.value.firstOrNull { it.step.live }
        val b = NotificationCompat.Builder(this, "near").setSmallIcon(R.drawable.ic_stat).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(openApp(this))
        if (j == null) return b.setContentTitle(loc.getString(R.string.near_open_note)).setContentText(loc.getString(R.string.near_open_note_sub, AppHost(app).name)).addAction(0, loc.getString(R.string.near_turn_off), act(OFF)).build()
        val l = loc.resources.configuration.locales[0]
        return b.setContentTitle(loc.getString(if (j.incoming) R.string.near_from else R.string.near_to, j.peer))
            .setContentText(if (j.step == Step.WAITING) loc.getString(R.string.near_waiting) else listOfNotNull(if (j.speed > 0) formatSize(j.speed, l) + loc.getString(R.string.per_second) else null, if (j.left >= 0) duration(loc, j.left) else null, j.file).joinToString(" • "))
            .setProgress(100, (j.fraction * 100).toInt(), j.step == Step.WAITING).addAction(0, loc.getString(R.string.cancel), act(STOP)).build()
    }

    companion object {
        const val ID = 3; private const val ASK = 4; private const val DONE = 5
        const val YES = "kabul"; const val NO = "ret"; const val STOP = "dur"; const val OFF = "kapat"
        fun start(c: Context) { runCatching { ContextCompat.startForegroundService(c, Intent(c, NearbyService::class.java)) } }
        private fun act(c: Context, a: String) = PendingIntent.getService(c, a.hashCode(), Intent(c, NearbyService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE)
        private fun openApp(c: Context) = PendingIntent.getActivity(c, 7, Intent(c, MainActivity::class.java).setAction(MainActivity.NEARBY).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE)
        fun duration(c: Context, s: Long): String = when { s < 60 -> c.getString(R.string.left_s, s.coerceAtLeast(1).toInt()); s < 3600 -> c.getString(R.string.left_m, (s / 60).toInt()); else -> c.getString(R.string.left_h, (s / 3600).toInt(), (s % 3600 / 60).toInt()) }
        private fun channels(app: App) {
            if (Build.VERSION.SDK_INT < 26) return; val nm = app.getSystemService(NotificationManager::class.java); val l = app.loc
            nm.createNotificationChannel(NotificationChannel("near", l.getString(R.string.near), NotificationManager.IMPORTANCE_LOW))
            nm.createNotificationChannel(NotificationChannel("nearask", l.getString(R.string.near_ask_channel), NotificationManager.IMPORTANCE_HIGH))
        }

        /** Uygulama açık değilken gelen istek bildirimle sorulur. [n] dışarıdan gelir: motor daha kurulurken app.nearby istenirse ikinci bir kopya doğar. */
        fun watch(app: App, n: Nearby) {
            val nm = app.getSystemService(NotificationManager::class.java)
            app.ops.scope.launch { n.jobs.map { l -> l.any { it.step.live } }.distinctUntilChanged().collect { if (it) start(app) } }
            app.ops.scope.launch { n.ask.collect { a ->
                if (a == null || app.front) { nm.cancel(ASK); return@collect }
                channels(app); val l = app.loc; val loc = l.resources.configuration.locales[0]
                val b = NotificationCompat.Builder(app, "nearask").setSmallIcon(R.drawable.ic_stat).setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_MESSAGE).setContentIntent(openApp(app)).setAutoCancel(a.text != null)
                if (a.text != null) b.setContentTitle(l.getString(R.string.near_text_from, a.peer.name)).setContentText(a.text.take(120))
                else b.setContentTitle(l.getString(R.string.near_wants, a.peer.name)).setContentText(l.resources.getQuantityString(R.plurals.files_n, a.files.size, a.files.size) + ", " + formatSize(a.total, loc)).setTimeoutAfter(120_000).addAction(0, l.getString(R.string.near_no), act(app, NO)).addAction(0, l.getString(R.string.near_yes), act(app, YES))
                runCatching { nm.notify(ASK, b.build()) }
            } }
        }
        fun got(app: App, from: String, count: Int) {
            channels(app); val l = app.loc
            runCatching { app.getSystemService(NotificationManager::class.java).notify(DONE, NotificationCompat.Builder(app, "near").setSmallIcon(R.drawable.ic_stat).setAutoCancel(true).setContentIntent(openApp(app)).setContentTitle(l.resources.getQuantityString(R.plurals.near_got, count, count)).setContentText(from).build()) }
        }
    }
}
