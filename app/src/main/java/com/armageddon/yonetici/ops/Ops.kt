package com.armageddon.yonetici.ops

import com.armageddon.yonetici.App
import android.content.Intent
import android.media.MediaScannerConnection
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.HistoryKind
import com.armageddon.yonetici.data.HistoryStatus
import com.armageddon.yonetici.data.OperationHistory
import com.armageddon.yonetici.data.AuthException
import com.armageddon.yonetici.data.IntoItselfException
import com.armageddon.yonetici.data.LockedRar
import com.armageddon.yonetici.data.NeedUsbAccess
import com.armageddon.yonetici.data.NoSpaceException
import com.armageddon.yonetici.data.NotInstallable
import com.armageddon.yonetici.data.NotOurs
import com.armageddon.yonetici.data.PasswordNeeded
import com.armageddon.yonetici.data.Progress
import com.armageddon.yonetici.data.WrongPassword
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.CancellationException

data class OpState(@param:StringRes val title: Int, val name: String, val done: Long, val total: Long, val paused: Boolean = false, val rate: Long = 0L, val canPause: Boolean = false, val cancelRequested: Boolean = false) {
    val fraction get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
}
class UsbRequest(val root: String, val retry: () -> Unit)
class Msg(val text: String, @param:StringRes val label: Int = R.string.undo, val undo: (() -> Unit)? = null)

/** Uzun işlemler ekrandan bağımsız, sırayla çalışır. Kısa sürmezse bildirimli servis uygulamayı ayakta tutar. */
class Ops(private val app: App) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val state = MutableStateFlow<OpState?>(null)
    val messages = MutableSharedFlow<Msg>(extraBufferCapacity = 16)
    val history = OperationHistory(app)
    /** Dosyalar değişince artar; açık listeler kendini yeniler. */
    val version = MutableStateFlow(0)
    /** Yazma izni bekleyen USB. İzin verilince işlem baştan çalışır. */
    val usb = MutableStateFlow<UsbRequest?>(null)
    private val mutex = Mutex()
    @Volatile private var current: Progress? = null

    fun togglePause() { current?.togglePause() }
    fun cancel() { current?.let { progress -> progress.cancelled = true; state.update { it?.copy(cancelRequested = true) } } }
    fun say(text: String, undo: (() -> Unit)? = null) { messages.tryEmit(Msg(text, undo = undo)) }

    /** [fail] true dönerse hata orada ele alınmıştır. */
    fun <T> run(@StringRes title: Int, done: (T) -> Msg?, fail: ((Throwable) -> Boolean)? = null, canPause: Boolean = false, history: HistoryKind? = null, historyStatus: (T) -> HistoryStatus = { HistoryStatus.COMPLETED }, block: (Progress) -> T) {
        scope.launch {
            mutex.withLock {
                val p = Progress { progress -> state.update { previous -> OpState(title, progress.current, progress.done, progress.total, progress.paused, progress.bytesPerSecond(), canPause, progress.cancelled || previous?.cancelRequested == true) } }
                current = p
                state.value = OpState(title, "", 0, 0, canPause = canPause)
                val service = launch {
                    delay(700)
                    runCatching { ContextCompat.startForegroundService(app, Intent(app, OpService::class.java)) }
                }
                try {
                    val r = withContext(Dispatchers.IO) { block(p) }
                    done(r)?.let { messages.tryEmit(it) }
                    history?.let { kind -> runCatching { this@Ops.history.append(kind, historyStatus(r)) } }
                } catch (e: CancellationException) {
                    history?.let { kind -> runCatching { this@Ops.history.append(kind, HistoryStatus.CANCELLED) } }
                    say(app.loc.getString(R.string.cancelled))
                } catch (e: NeedUsbAccess) {
                    history?.let { kind -> runCatching { this@Ops.history.append(kind, HistoryStatus.PERMISSION) } }
                    usb.value = UsbRequest(e.root) { run(title, done, fail, canPause, history, historyStatus, block) }
                } catch (e: Throwable) {
                    history?.let { kind -> runCatching { this@Ops.history.append(kind, HistoryStatus.FAILED) } }
                    if (fail?.invoke(e) != true) say(errorText(e))
                } finally {
                    service.cancel()
                    current = null
                    state.value = null
                    if (p.touched.isNotEmpty()) MediaScannerConnection.scanFile(app, p.touched.distinct().takeLast(20_000).toTypedArray(), null, null)
                    version.value++
                }
            }
        }
    }

    fun errorText(e: Throwable): String = when (e) {
        is NoSpaceException -> app.loc.getString(R.string.err_space)
        is IntoItselfException -> app.loc.getString(R.string.err_into_itself)
        is LockedRar -> app.loc.getString(R.string.err_rar)
        is WrongPassword, is PasswordNeeded -> app.loc.getString(R.string.err_archive_password)
        is NotInstallable -> app.loc.getString(R.string.install_unreadable)
        is NotOurs -> app.loc.getString(R.string.update_not_ours)
        is com.armageddon.yonetici.data.CloudFull -> app.loc.getString(R.string.err_cloud_full)
        is com.armageddon.yonetici.data.NoRight -> app.loc.getString(R.string.err_no_right)
        is com.armageddon.yonetici.data.Reconnect -> app.loc.getString(R.string.err_reconnect)
        is com.armageddon.yonetici.data.GoogleTrouble -> app.loc.getString(R.string.err_google) + " (${e.code})"
        is java.io.FileNotFoundException -> app.loc.getString(R.string.err_gone)
        is AuthException -> app.loc.getString(R.string.err_auth)
        is FileAlreadyExistsException -> app.loc.getString(R.string.err_exists)
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException -> app.loc.getString(R.string.err_connect)
        is javax.net.ssl.SSLException -> {
            // Sertifika sorunu ile "karşıda https yok" ayrı şeyler, çözümleri de ayrı.
            val cert = e is javax.net.ssl.SSLPeerUnverifiedException || generateSequence<Throwable>(e) { it.cause }.take(8)
                .any { it is java.security.cert.CertificateException || it is java.security.cert.CertPathValidatorException }
            app.loc.getString(if (cert) R.string.err_cert else R.string.err_tls)
        }
        else -> app.loc.getString(R.string.err_generic, (e.message ?: e.javaClass.simpleName).take(120))
    }
}
