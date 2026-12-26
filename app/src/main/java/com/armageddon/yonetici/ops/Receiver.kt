package com.armageddon.yonetici.ops

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.armageddon.yonetici.App
import com.armageddon.yonetici.data.Channel
import com.armageddon.yonetici.data.Progress
import com.armageddon.yonetici.data.Transfer
import com.armageddon.yonetici.data.WrongCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

data class Incoming(val id: Int, val name: String, val size: Long, val done: Long, val finished: Boolean, val failed: Boolean = false, val started: Long = 0)
data class ReceiveState(val code: String = "", val address: String? = null, val port: Int = 0, val files: List<Incoming> = emptyList())

fun localAddress(): String? = runCatching {
    NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
        .sortedBy { n -> listOf("wlan", "eth").indexOfFirst { n.name.startsWith(it) }.let { if (it < 0) 9 else it } }
        .flatMap { it.inetAddresses.toList() }.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
}.getOrNull()

/** Telefondan dosya alan taraf. Yalnız "Telefondan al" ekranı açıkken dinler. */
class Receiver(private val app: App) {
    val state = MutableStateFlow(ReceiveState())
    @Volatile var dest: File? = null
    @Volatile private var server: ServerSocket? = null
    @Volatile private var client: Socket? = null
    private var wrong = 0
    private var seq = 0
    private val rnd = SecureRandom()
    private var reg: NsdManager.RegistrationListener? = null

    fun newCode() { wrong = 0; state.update { it.copy(code = "%06d".format(java.util.Locale.ROOT, rnd.nextInt(1_000_000))) } }

    @Synchronized fun start() {
        if (server != null) return
        newCode()
        val s = ServerSocket().apply { reuseAddress = true }
        try { s.bind(InetSocketAddress(PORT)) } catch (e: java.io.IOException) { s.bind(InetSocketAddress(0)) }
        server = s
        state.update { it.copy(address = localAddress(), port = s.localPort, files = emptyList()) }
        Thread({ loop(s) }, "tv-receive").start()
        val info = NsdServiceInfo().apply { serviceName = "Armageddon ${Build.MODEL}".take(60); serviceType = Transfer.SERVICE; port = s.localPort }
        val l = object : NsdManager.RegistrationListener {
            override fun onRegistrationFailed(i: NsdServiceInfo?, e: Int) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo?, e: Int) {}
            override fun onServiceRegistered(i: NsdServiceInfo?) {}
            override fun onServiceUnregistered(i: NsdServiceInfo?) {}
        }
        runCatching { app.getSystemService(NsdManager::class.java).registerService(info, NsdManager.PROTOCOL_DNS_SD, l); reg = l }
    }

    @Synchronized fun stop() {
        runCatching { server?.close() }; server = null
        runCatching { client?.close() }
        reg?.let { l -> runCatching { app.getSystemService(NsdManager::class.java).unregisterService(l) } }; reg = null
        state.update { it.copy(code = "") }
    }

    private fun loop(s: ServerSocket) {
        while (!s.isClosed) {
            val c = try { s.accept() } catch (e: java.io.IOException) { return }
            // Aynı anda tek bağlantı: kod denemeleri de böylece sıraya girer.
            client = c
            try { c.use { handle(it) } } catch (e: Exception) {
                if (e is WrongCode) { if (++wrong >= 5) newCode(); Thread.sleep(1000) }
                state.update { st -> st.copy(files = st.files.map { if (it.finished) it else it.copy(failed = true) }) }
            }
            client = null
        }
    }

    private fun handle(c: Socket) {
        c.soTimeout = 20_000; c.tcpNoDelay = true
        val ch = Channel.open(c.getInputStream(), c.getOutputStream(), state.value.code, tv = true)
        wrong = 0
        c.soTimeout = 60_000
        val base = seq
        var last = 0L
        val p = Progress()
        try {
            Transfer.receive(ch, dest ?: return, p) { i, name, size, done, fin ->
                seq = maxOf(seq, base + i + 1)
                val now = System.nanoTime()
                if (done == 0L || fin || now - last > 200_000_000) {
                    last = now
                    state.update { st ->
                        val old = st.files.firstOrNull { it.id == base + i }
                        val n = Incoming(base + i, name, size, done, fin, false, old?.started ?: System.currentTimeMillis())
                        st.copy(files = (listOf(n) + st.files.filter { it.id != n.id }).take(50))
                    }
                }
            }
        } finally {
            if (p.touched.isNotEmpty()) {
                android.media.MediaScannerConnection.scanFile(app, p.touched.toTypedArray(), null, null)
                app.ops.version.update { it + 1 }
            }
        }
    }

    companion object { const val PORT = 48217 }
}

data class TvDevice(val name: String, val host: String, val port: Int)

/** Aynı Wi-Fi'daki TV'leri bulur. */
class TvFinder(app: App) {
    val found = MutableStateFlow<List<TvDevice>>(emptyList())
    private val nsd = app.getSystemService(NsdManager::class.java)
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var busy = false
    private val listener = object : NsdManager.DiscoveryListener {
        override fun onStartDiscoveryFailed(t: String?, e: Int) {}
        override fun onStopDiscoveryFailed(t: String?, e: Int) {}
        override fun onDiscoveryStarted(t: String?) {}
        override fun onDiscoveryStopped(t: String?) {}
        override fun onServiceFound(i: NsdServiceInfo) { synchronized(queue) { queue.add(i) }; next() }
        override fun onServiceLost(i: NsdServiceInfo) { found.update { l -> l.filter { it.name != i.serviceName } } }
    }
    /** Android aynı anda tek adres çözer, bu yüzden sıraya konur. */
    @Suppress("DEPRECATION")
    private fun next() {
        val i = synchronized(queue) { if (busy) return; queue.removeFirstOrNull()?.also { busy = true } } ?: return
        runCatching {
            nsd.resolveService(i, object : NsdManager.ResolveListener {
                override fun onResolveFailed(s: NsdServiceInfo?, e: Int) { busy = false; next() }
                override fun onServiceResolved(s: NsdServiceInfo) {
                    val h = s.host?.hostAddress
                    if (h != null) found.update { l -> l.filter { it.name != s.serviceName } + TvDevice(s.serviceName, h, s.port) }
                    busy = false; next()
                }
            })
        }.onFailure { busy = false }
    }
    fun start() { runCatching { nsd.discoverServices(Transfer.SERVICE, NsdManager.PROTOCOL_DNS_SD, listener) } }
    fun stop() { runCatching { nsd.stopServiceDiscovery(listener) } }
}
