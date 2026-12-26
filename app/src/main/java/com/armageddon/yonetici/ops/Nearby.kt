package com.armageddon.yonetici.ops

import com.armageddon.yonetici.data.Disk
import com.armageddon.yonetici.data.FileOps
import com.armageddon.yonetici.data.HttpBad
import com.armageddon.yonetici.data.Identity
import com.armageddon.yonetici.data.MiniServer
import com.armageddon.yonetici.data.NoSpaceException
import com.armageddon.yonetici.data.Progress
import com.armageddon.yonetici.data.Req
import com.armageddon.yonetici.data.Res
import com.armageddon.yonetici.data.enc
import com.armageddon.yonetici.data.httpCall
import com.armageddon.yonetici.data.upTo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Aynı ağdaki cihaz. [id] sertifikasının parmak izidir. [fixed]: çoklu yayınla değil adresiyle bulundu, kendiliğinden düşmez. */
data class Peer(val id: String, val name: String, val model: String, val type: String, val host: String, val port: Int, val https: Boolean, val seen: Long = 0, val fixed: Boolean = false)

/** Gönderilecek dosya. [name] klasör gönderilirken "Klasör/dosya" biçimindedir. */
class Outgoing(val name: String, val size: Long, val type: String, val modified: Long = 0, val text: String? = null, val open: () -> InputStream)
class Offer(val id: String, val name: String, val size: Long, val type: String, val sha: String?, val modified: Long)

enum class Step { WAITING, RUNNING, DONE, PARTIAL, REFUSED, BUSY, PIN, NO_SPACE, FAILED, CANCELLED; val live get() = this == WAITING || this == RUNNING }
data class Job(
    val id: Int, val incoming: Boolean, val peer: String, val count: Int, val total: Long, val step: Step, val file: String = "", val index: Int = 0,
    val done: Long = 0, val speed: Long = 0, val failed: Int = 0, val paths: List<String> = emptyList(),
) {
    val fraction get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else if (step == Step.DONE) 1f else 0f
    /** Kalan süre, saniye. Henüz bilinmiyorsa -1. */
    val left get() = if (speed > 0 && total > done) (total - done) / speed else -1
}

/** Karşı tarafın gönderme isteği; kullanıcı yanıtlayana kadar hiçbir dosya inmez. */
class Ask(val peer: Peer, val known: Boolean, val files: List<Offer>, val text: String?, val web: Boolean = false) {
    /** Tarayıcıdan gelen istekte: ekran kapanana kadar bir daha sorulmasın. */
    @Volatile var stay = false
    val total get() = files.sumOf { it.size }
    val answer = CompletableFuture<Boolean>()
}

/** Motorun uygulamadan istedikleri. Testte sahtesi konur. */
interface NearbyHost {
    val name: String
    val model: String
    val type: String
    fun dest(): File
    fun trusted(id: String): Boolean
    /** Çoklu yayın paketlerini duyabilmek için Wi-Fi kilidi. */
    fun radio(on: Boolean) {}
    fun arrived(from: String, paths: List<String>) {}
    fun usb(root: String) {}
}

/** Wi-Fi, kablo ve bağlantı noktası arabirimleri. Mobil veri (rmnet, ccmni) ve VPN dışarıda kalır. */
private val LAN = listOf("wlan", "eth", "swlan", "softap", "ap", "br", "en", "rndis", "usb", "ncm", "p2p", "bt-pan")
fun lanInterfaces(): List<Pair<NetworkInterface, Inet4Address>> = runCatching {
    NetworkInterface.getNetworkInterfaces().toList().filter { n -> n.isUp && !n.isLoopback && !n.isPointToPoint && LAN.any { n.name.startsWith(it) } }
        .sortedBy { n -> LAN.indexOfFirst { n.name.startsWith(it) } }
        .flatMap { n -> n.inetAddresses.toList().filterIsInstance<Inet4Address>().filter { !it.isLinkLocalAddress }.map { n to it } }
}.getOrDefault(emptyList())

/** Yakındaki cihazlarla dosya alıp verme. LocalSend protokolü 2 ile konuşur; veri yalnız yerel ağda ve şifreli gider. */
class Nearby(private val env: NearbyHost, private val me: () -> Identity, private val basePort: Int = PORT, private val group: String = GROUP) {
    val peers = MutableStateFlow<List<Peer>>(emptyList())
    val jobs = MutableStateFlow<List<Job>>(emptyList())
    val ask = MutableStateFlow<Ask?>(null)
    /** Dinlenen kapı; kapalıyken 0. */
    val port = MutableStateFlow(0)
    private val holders = HashSet<String>()
    @Volatile private var server: MiniServer? = null
    @Volatile private var udp: MulticastSocket? = null
    @Volatile private var looking = false
    private val pool = Executors.newCachedThreadPool { r -> Thread(r, "yakin").apply { isDaemon = true } }
    private val ids = java.util.concurrent.atomic.AtomicInteger()

    // ---- Açma kapama: ekran, "her zaman açık" ayarı ve süren aktarım ayrı ayrı tutar.
    @Synchronized fun hold(who: String) { holders += who; if (who == "ekran") looking = true; if (server == null) up() else if (who == "ekran") pool.execute { announce() } }
    @Synchronized fun release(who: String) { holders -= who; if (who == "ekran") looking = false; if (holders.isEmpty() && jobs.value.none { it.step.live }) down() }
    @Synchronized private fun idle() { if (holders.isEmpty() && jobs.value.none { it.step.live }) down() }

    private fun up() {
        val id = me()
        val s = MiniServer(listOf(basePort) + (1..5).map { basePort + 100 + it }, id.ssl, "yakin-sunucu", ::serve).start()
        server = s; port.value = s.port
        env.radio(true)
        val u = runCatching { MulticastSocket(null as java.net.SocketAddress?).apply { reuseAddress = true; bind(InetSocketAddress(basePort)); timeToLive = 1 } }.getOrNull()
        udp = u
        if (u != null) Thread({ listen(u) }, "yakin-dinle").apply { isDaemon = true }.start()
        Thread({ beat(s) }, "yakin-duyur").apply { isDaemon = true }.start()
    }
    private fun down() {
        server?.stop(); server = null; port.value = 0
        runCatching { udp?.close() }; udp = null
        env.radio(false); peers.value = emptyList(); ask.value?.answer?.complete(false)
    }

    // ---- Keşif
    private fun info(): JSONObject = JSONObject().put("alias", env.name).put("version", "2.0").put("deviceModel", env.model).put("deviceType", env.type)
        .put("fingerprint", me().fingerprint).put("port", port.value).put("protocol", "https").put("download", false)

    private val joined = HashSet<String>()
    private fun announce() {
        val u = udp ?: return
        val b = info().put("announce", true).put("announcement", true).toString().toByteArray(); val g = InetAddress.getByName(group)
        for ((n, a) in lanInterfaces()) runCatching {
            // Wi-Fi sonradan bağlandıysa gruba o zaman girilir.
            synchronized(joined) { if (joined.add("${n.name}$a${u.hashCode()}")) runCatching { u.joinGroup(InetSocketAddress(g, basePort), n) } }
            u.networkInterface = n; u.send(DatagramPacket(b, b.size, g, basePort))
        }
    }
    private fun beat(s: MiniServer) {
        var n = 0; var scanned = 0L
        while (server === s) {
            if (looking || n < 3) announce()
            val now = System.nanoTime() / 1_000_000
            peers.update { l -> l.filter { it.fixed || now - it.seen < 35_000 } }
            // Bazı modemler çoklu yayını iletmez. Kimse çıkmadıysa ağdaki adresler tek tek sorulur.
            if (looking && n >= 3 && peers.value.isEmpty() && (scanned == 0L || now - scanned > 30_000)) { scanned = now; scan() }
            try { Thread.sleep(when (n++) { 0 -> 400L; 1 -> 1600L; 2 -> 2000L; else -> 8000L }) } catch (e: InterruptedException) { return }
        }
    }
    private fun listen(u: MulticastSocket) {
        val b = ByteArray(8192)
        while (!u.isClosed) {
            val p = DatagramPacket(b, b.size)
            try { u.receive(p) } catch (e: IOException) { if (u.isClosed) return; Thread.sleep(200); continue }
            val o = runCatching { JSONObject(String(p.data, p.offset, p.length)) }.getOrNull() ?: continue
            val x = peerOf(o, p.address.hostAddress.orEmpty()) ?: continue
            if (o.optBoolean("announce", o.optBoolean("announcement"))) pool.execute { runCatching { register(x) } } else add(x)
        }
    }
    private fun peerOf(o: JSONObject, host: String, port: Int = 0, https: Boolean = true): Peer? {
        val id = o.optString("fingerprint"); if (id.isEmpty() || id.equals(me().fingerprint, true)) return null
        return Peer(id.uppercase(), clean(o.optString("alias")).ifEmpty { host }, clean(o.optString("deviceModel").takeIf { it != "null" }.orEmpty()), o.optString("deviceType"), host.substringBefore('%'),
            o.optInt("port", port).takeIf { it in 1..65535 } ?: return null, if (o.has("protocol")) o.optString("protocol") != "http" else https, System.nanoTime() / 1_000_000)
    }
    private fun add(p: Peer) = peers.update { l -> (l.filter { it.id != p.id } + p.copy(fixed = p.fixed || l.any { it.id == p.id && it.fixed && it.host == p.host })).sortedBy { it.name.lowercase() } }

    /** Kendimizi tanıtır, karşılığında karşıdakini öğreniriz. HTTPS'te kimlik sertifikadan okunur. */
    private fun register(x: Peer, connect: Int = 3000) {
        val a = httpCall(x.host, x.port, if (x.https) me().ssl else null, "POST", "$API/register", info().toString().toByteArray(), connectMs = connect, readMs = 6000)
        if (a.code != 200) throw HttpBad(a.code, "register")
        val o = JSONObject(String(a.body)); if (a.cert != null) o.put("fingerprint", Identity.fingerprintOf(a.cert))
        o.remove("protocol"); o.remove("port")
        peerOf(o, x.host, x.port, x.https)?.let { add(it.copy(fixed = x.fixed)) }
    }
    /** Elle yazılan adres. Bulunursa listeye girer. */
    fun find(address: String): Boolean {
        val h = address.trim().removePrefix("http://").removePrefix("https://").trimEnd('/'); val host = h.substringBefore(':'); val p = h.substringAfter(':', "").toIntOrNull() ?: basePort
        return listOf(true, false).any { s -> runCatching { register(Peer("", "", "", "", host, p, s, fixed = true)) }.isSuccess && peers.value.any { it.host == host && it.port == p } }
    }
    private fun scan() {
        val net = lanInterfaces().take(2).map { it.second.hostAddress.orEmpty() }
        val run = Executors.newFixedThreadPool(40) { r -> Thread(r, "yakin-tara").apply { isDaemon = true } }
        for (ip in net) for (i in 1..254) { val h = ip.substringBeforeLast('.') + ".$i"; if (h != ip) run.execute { if (looking) runCatching { register(Peer("", "", "", "", h, basePort, true, fixed = true), 700) } } }
        run.shutdown(); run.awaitTermination(25, TimeUnit.SECONDS)
    }

    // ---- Alma
    private class Slot(val offer: Offer, val token: String) { var state = 0; var tries = 0 }
    private class Session(val id: String, val ip: String, val peer: Peer, val job: Int, val files: Map<String, Slot>, val dest: File) {
        val tops = HashMap<String, String>(); val paths = ArrayList<String>(); val progress = Progress(); val meter = Meter()
        @Volatile var ended = false; @Volatile var touched = System.nanoTime(); var busy = 0; var index = 0
    }
    @Volatile private var session: Session? = null
    @Volatile private var pending: Pair<String, Ask>? = null
    private val gate = Any()

    private fun json(code: Int, o: JSONObject) = Res(code, o.toString().toByteArray())
    private fun no(code: Int, why: String): Nothing = throw HttpBad(code, why)

    private fun serve(r: Req): Res {
        val p = r.path.trimEnd('/')
        return when {
            p.endsWith("/register") && r.method == "POST" -> {
                val o = JSONObject(String(r.body.upTo(64 * 1024)))
                // Başka cihazın adıyla kayıt olunamasın: parmak izi sunulan sertifikanınki olmalı.
                val real = r.cert?.let { Identity.fingerprintOf(it) }
                if (real == null || real.equals(o.optString("fingerprint"), true)) peerOf(o, r.ip)?.let { add(it) }
                json(200, info().apply { remove("port"); remove("protocol") })
            }
            p.endsWith("/info") && r.method == "GET" -> json(200, info().apply { remove("port"); remove("protocol") })
            p == "$API/prepare-upload" && r.method == "POST" -> prepare(r)
            p == "$API/upload" && r.method == "POST" -> upload(r)
            p == "$API/cancel" && r.method == "POST" -> { cancelled(r.ip, r.query["sessionId"]); Res(200) }
            else -> no(404, "not found")
        }
    }

    private fun prepare(r: Req): Res {
        val o = try { JSONObject(String(r.body.upTo(4 shl 20))) } catch (e: org.json.JSONException) { no(400, "json") }
        val who = o.optJSONObject("info") ?: no(400, "info"); val list = o.optJSONObject("files") ?: no(400, "files")
        val real = r.cert?.let { Identity.fingerprintOf(it) }
        if (real != null && !real.equals(who.optString("fingerprint"), true)) no(403, "fingerprint")
        val peer = peerOf(who, r.ip) ?: Peer(real.orEmpty(), clean(who.optString("alias")).ifEmpty { r.ip }, "", "", r.ip, who.optInt("port", basePort), true)
        var text: String? = null
        val offers = list.keys().asSequence().map { k ->
            val f = list.getJSONObject(k)
            f.optString("preview").takeIf { list.length() == 1 && f.has("preview") && !f.isNull("preview") && f.optString("fileType").startsWith("text") }?.let { text = it }
            Offer(k, f.optString("fileName"), f.optLong("size").coerceAtLeast(0), f.optString("fileType"), f.optString("sha256").takeIf { it.length == 64 },
                runCatching { Instant.parse(f.getJSONObject("metadata").getString("modified")).toEpochMilli() }.getOrDefault(0))
        }.toList()
        if (offers.isEmpty()) no(400, "empty")
        val a = Ask(peer, real != null, offers, text); val sid = UUID.randomUUID().toString()
        // Yazı mesajı dosya indirmez: gönderen beklemesin, yazı ekranda kalsın.
        if (text != null) { if (ask.value != null) no(409, "busy"); ask.value = a; return Res(204) }
        return json(200, admit(r.ip, a, sid, real != null && env.trusted(real)) { r.gone(400) })
    }

    /** Kullanıcıya sorar, kabul edilirse oturumu açar. [gone] kısa süre bekler ve gönderen vazgeçtiyse true döner. */
    private fun admit(ip: String, a: Ask, sid: String, trusted: Boolean, gone: () -> Boolean): JSONObject {
        val peer = a.peer; val offers = a.files
        synchronized(gate) { if (session != null || pending != null) no(409, "busy"); pending = ip to a }
        try {
            if (trusted) a.answer.complete(true) else ask.value = a
            val until = System.nanoTime() + ASK_MS * 1_000_000
            while (!a.answer.isDone) if (System.nanoTime() > until || gone()) a.answer.complete(false)
            if (!a.answer.get()) no(403, "rejected")
            val dest = env.dest()
            if (!Disk.mkdirs(dest)) no(500, "folder")
            val job = Job(ids.incrementAndGet(), true, peer.name, offers.size, a.total, Step.RUNNING)
            try { FileOps.ensureSpace(dest, a.total) } catch (e: NoSpaceException) { put(job.copy(step = Step.NO_SPACE)); no(500, "space") }
            val s = Session(sid, ip, peer, job.id, offers.associate { it.id to Slot(it, UUID.randomUUID().toString()) }, dest)
            synchronized(gate) { session = s; pending = null }
            put(job); pool.execute { watch(s) }
            return JSONObject().put("sessionId", sid).put("files", JSONObject().apply { s.files.forEach { (k, v) -> put(k, v.token) } })
        } finally { synchronized(gate) { if (pending?.second === a) pending = null }; ask.update { if (it === a) null else it } }
    }

    // ---- Tarayıcıdan alma (WebDrop): aynı onay, aynı oturum, aynı aktarım listesi.
    fun webAsk(ip: String, a: Ask, trusted: Boolean, gone: () -> Boolean) = admit(ip, a, UUID.randomUUID().toString(), trusted, gone)
    fun webUpload(r: Req) = upload(r)
    fun webCancel(ip: String, sid: String?) = cancelled(ip, sid)
    fun webAlive(ip: String, sid: String?) = session?.let { it.ip == ip && it.id == sid && !it.ended } == true

    /** Gönderen bağlantıyı koparıp hiç dönmezse oturum açık kalmasın. */
    private fun watch(s: Session) { while (!s.ended) { Thread.sleep(500); if (synchronized(s) { s.busy == 0 } && System.nanoTime() - s.touched > IDLE_MS * 1_000_000) end(s, Step.FAILED) } }

    private fun upload(r: Req): Res {
        val sid = r.query["sessionId"]; val fid = r.query["fileId"]; val token = r.query["token"]
        if (sid == null || fid == null || token == null) no(400, "missing")
        val s = session?.takeIf { it.id == sid && it.ip == r.ip && !it.ended } ?: no(403, "session")
        val f = s.files[fid] ?: no(403, "file")
        if (!MessageDigest.isEqual(f.token.toByteArray(), token.toByteArray())) no(403, "token")
        synchronized(s) { if (f.state != 0) no(403, "state"); f.state = 1; f.tries++; s.busy++; s.index++ }
        var got = 0L; var ok = false; var path: String? = null
        try {
            r.timeout(20_000)
            val out = target(s, f.offer.name); val tmp = File(out.parentFile, ".${System.nanoTime()}.part")
            step(s.job) { it.copy(file = out.name, index = s.index) }
            val sha = f.offer.sha?.let { MessageDigest.getInstance("SHA-256") }
            try {
                Disk.output(tmp).use { o ->
                    val b = ByteArray(1 shl 18)
                    while (true) {
                        if (s.ended) throw CancellationException()
                        val n = r.body.read(b); if (n < 0) break
                        got += n; if (got > f.offer.size) no(400, "size")
                        o.write(b, 0, n); sha?.update(b, 0, n); s.touched = System.nanoTime()
                        s.meter.add(n.toLong())?.let { v -> step(s.job) { it.copy(done = s.meter.done, speed = v) } }
                    }
                    if (got == f.offer.size) Disk.sync(o)
                }
                if (got != f.offer.size) no(400, "size")
                if (sha != null && !sha.digest().joinToString("") { "%02x".format(it) }.equals(f.offer.sha, true)) no(422, "checksum")
                val at = synchronized(s) { FileOps.freeName(out.parentFile!!, out.name).also { if (!Disk.rename(tmp, it)) throw IOException(it.path) } }
                if (f.offer.modified > 0) at.setLastModified(f.offer.modified)
                path = at.path; ok = true
            } finally { if (tmp.exists()) Disk.delete(tmp) }
            return Res(200)
        } catch (e: com.armageddon.yonetici.data.NeedUsbAccess) { env.usb(e.root); no(500, "usb") }
        finally {
            s.touched = System.nanoTime()
            val done = synchronized(s) {
                s.busy--
                // Kopan dosya bir kez daha denenebilir.
                f.state = if (ok) 2 else if (f.tries < 3 && !s.ended) { s.meter.take(got); s.index--; 0 } else 3
                path?.let { s.paths += it }
                s.files.values.none { it.state < 2 }
            }
            if (done) end(s, if (s.files.values.all { it.state == 2 }) Step.DONE else Step.PARTIAL)
        }
    }
    private fun end(s: Session, why: Step) {
        synchronized(s) { if (s.ended) return; s.ended = true }
        synchronized(gate) { if (session === s) session = null }
        val lost = s.files.values.count { it.state != 2 }; val p = synchronized(s) { s.paths.toList() }
        step(s.job) { it.copy(step = if (why == Step.FAILED && p.isNotEmpty()) Step.PARTIAL else why, done = if (why == Step.DONE) it.total else it.done, speed = 0, failed = lost, paths = p) }
        if (p.isNotEmpty()) env.arrived(s.peer.name, p)
        idle()
    }
    /** Klasörle gelen dosyalar tek bir yeni klasörde toplanır; var olan klasöre karışmaz. */
    private fun target(s: Session, raw: String): File = synchronized(s) {
        val parts = safePath(raw); if (parts.size == 1) return File(s.dest, parts[0])
        val top = s.tops.getOrPut(parts[0]) { FileOps.freeName(s.dest, parts[0], true).also { if (!Disk.mkdirs(it)) throw IOException(it.path) }.name }
        val dir = parts.subList(1, parts.size - 1).fold(File(s.dest, top)) { a, b -> File(a, b) }
        if (!Disk.mkdirs(dir)) throw IOException(dir.path)
        File(dir, parts.last())
    }
    /** Karşı taraf vazgeçti: ya bize gönderdiğinden ya bizden aldığından. */
    private fun cancelled(ip: String, sid: String?) {
        pending?.takeIf { it.first == ip }?.second?.answer?.complete(false)
        session?.takeIf { it.ip == ip && (sid == null || it.id == sid) }?.let { end(it, Step.CANCELLED) }
        outs.values.filter { it.peer.host == ip && sid != null && it.sid == sid }.forEach { it.stop = true; it.close() }
    }

    // ---- Gönderme
    private class Out(val peer: Peer) { @Volatile var stop = false; @Volatile var sid: String? = null; @Volatile var socket: Socket? = null; fun close() = runCatching { socket?.close() } }
    private val outs = java.util.concurrent.ConcurrentHashMap<Int, Out>()

    fun send(peer: Peer, items: List<Outgoing>, pin: String? = null): Int {
        val job = Job(ids.incrementAndGet(), false, peer.name, items.size, items.sumOf { it.size }, Step.WAITING)
        val o = Out(peer); outs[job.id] = o; put(job)
        pool.execute {
            val r = try { push(o, job, items, pin).let { if (o.stop && it != Step.DONE) Step.CANCELLED else it } } catch (e: Throwable) { if (o.stop) Step.CANCELLED else Step.FAILED }
            outs.remove(job.id); step(job.id) { it.copy(step = r, speed = 0, done = if (r == Step.DONE) it.total else it.done) }; idle()
        }
        return job.id
    }
    private fun push(o: Out, job: Job, items: List<Outgoing>, pin: String?): Step {
        val p = o.peer; val ssl = if (p.https) me().ssl else null
        val right = { c: java.security.cert.X509Certificate -> Identity.fingerprintOf(c).equals(p.id, true) }
        val files = JSONObject()
        items.forEachIndexed { i, x -> files.put("f$i", JSONObject().put("id", "f$i").put("fileName", x.name).put("size", x.size).put("fileType", x.type).apply {
            if (x.text != null) put("preview", x.text); if (x.modified > 0) put("metadata", JSONObject().put("modified", Instant.ofEpochMilli(x.modified).toString()))
        }) }
        val a = httpCall(p.host, p.port, ssl, "POST", "$API/prepare-upload" + if (pin != null) "?pin=${enc(pin)}" else "", JSONObject().put("info", info()).put("files", files).toString().toByteArray(), readMs = 300_000, trust = right) { o.socket = it }
        when (a.code) { 204 -> return Step.DONE; 200 -> {}; 401 -> return Step.PIN; 403 -> return Step.REFUSED; 409 -> return Step.BUSY; else -> return Step.FAILED }
        val r = JSONObject(String(a.body)); val sid = r.getString("sessionId"); val tokens = r.getJSONObject("files"); o.sid = sid
        if (o.stop) { runCatching { httpCall(p.host, p.port, ssl, "POST", "$API/cancel?sessionId=${enc(sid)}", ByteArray(0), trust = right) }; return Step.CANCELLED }
        val m = Meter(); var bad = 0
        step(job.id) { it.copy(step = Step.RUNNING) }
        items.forEachIndexed { i, x ->
            // Karşı taraf yalnız bazı dosyaları seçmiş olabilir.
            val t = tokens.optString("f$i").ifEmpty { m.skip(x.size); return@forEachIndexed }
            step(job.id) { it.copy(file = x.name.substringAfterLast('/'), index = i + 1, done = m.done) }
            var sent = 0L
            val ok = try {
                httpCall(p.host, p.port, ssl, "POST", "$API/upload?sessionId=${enc(sid)}&fileId=f$i&token=${enc(t)}", length = x.size, readMs = 60_000, trust = right, onSocket = { o.socket = it }, write = { w ->
                    x.open().use { s ->
                        val b = ByteArray(1 shl 18)
                        while (sent < x.size) {
                            if (o.stop) throw CancellationException()
                            val n = s.read(b, 0, minOf(b.size.toLong(), x.size - sent).toInt()); if (n < 0) throw IOException("short")
                            w.write(b, 0, n); sent += n; m.add(n.toLong())?.let { v -> step(job.id) { it.copy(done = m.done, speed = v) } }
                        }
                    }
                }).code == 200
            } catch (e: IOException) { if (o.stop) throw e; false }
            if (!ok) { bad++; m.take(sent); m.skip(x.size) }
        }
        return if (bad == 0) Step.DONE else if (bad == items.size) Step.FAILED else { step(job.id) { it.copy(failed = bad) }; Step.PARTIAL }
    }

    fun cancel(id: Int) {
        // Yanıt beklenirken oturum numarası yoktur. Haber önce gider ki geç kalıp ardından gönderilen yeni isteği düşürmesin.
        outs[id]?.let { o -> o.stop = true; pool.execute {
            val sid = o.sid; if (sid != null) o.close()
            runCatching { httpCall(o.peer.host, o.peer.port, if (o.peer.https) me().ssl else null, "POST", "$API/cancel" + (sid?.let { "?sessionId=${enc(it)}" } ?: ""), ByteArray(0), readMs = 4000) }
            o.close()
        } }
        session?.takeIf { it.job == id }?.let { s -> pool.execute { end(s, Step.CANCELLED); runCatching { httpCall(s.peer.host, s.peer.port, if (s.peer.https) me().ssl else null, "POST", "$API/cancel?sessionId=${enc(s.id)}", ByteArray(0)) } } }
    }
    fun reply(a: Ask, yes: Boolean) { a.answer.complete(yes); ask.update { if (it === a) null else it } }
    fun forget(id: Int) = jobs.update { l -> l.filter { it.id != id || it.step.live } }
    private fun put(j: Job) = jobs.update { (listOf(j) + it).take(30) }
    private fun step(id: Int, f: (Job) -> Job) = jobs.update { l -> l.map { if (it.id == id) f(it) else it } }

    /** Aktarılan bayt ve yumuşatılmış hız. Ekran saniyede en çok beş kez yenilenir. */
    class Meter {
        @Volatile var done = 0L; private var mark = 0L; private var at = System.nanoTime(); private var speed = 0.0
        @Synchronized fun add(n: Long): Long? {
            done += n; mark += n; val now = System.nanoTime(); val dt = now - at; if (dt < 200_000_000) return null
            val v = mark * 1e9 / dt; speed = if (speed == 0.0) v else speed * .8 + v * .2; mark = 0; at = now; return speed.toLong()
        }
        @Synchronized fun take(n: Long) { done -= n }
        @Synchronized fun skip(n: Long) { done += n }
    }

    companion object {
        const val PORT = 53317; const val GROUP = "224.0.0.167"; const val API = "/api/localsend/v2"
        private const val ASK_MS = 120_000L; private const val IDLE_MS = 40_000L
        private fun clean(s: String) = s.filter { !it.isISOControl() }.trim().take(60)
        /** Karşıdan gelen ad güvenilmezdir: klasör dışına çıkamaz, gizli dosya olamaz. */
        fun safePath(raw: String): List<String> = raw.split('/', '\\').map { p ->
            var s = p.map { if (it.isISOControl() || it in ":*?\"<>|") '_' else it }.joinToString("").trim().trimStart('.').trimEnd('.', ' ')
            if (s.toByteArray().size > 200) { val e = s.substringAfterLast('.', "").take(12); var b = s.substringBeforeLast('.'); while (b.toByteArray().size > 180) b = b.dropLast(1); s = if (e.isEmpty()) b else "$b.$e" }
            s
        }.filter { it.isNotEmpty() }.takeLast(24).ifEmpty { listOf("dosya") }

        /** Seçilen dosya ve klasörleri gönderilecek listeye çevirir. */
        fun of(files: List<File>): List<Outgoing> = files.flatMap { f ->
            if (!f.isDirectory) listOf(out(f, f.name)) else f.walkTopDown().filter { it.isFile }.map { out(it, f.name + "/" + it.relativeTo(f).path) }.toList()
        }
        private fun out(f: File, n: String) = Outgoing(n, f.length(), runCatching { com.armageddon.yonetici.data.mimeOf(f.name) }.getOrDefault("application/octet-stream"), f.lastModified()) { f.inputStream() }
        fun text(t: String) = t.toByteArray().let { b -> Outgoing("mesaj.txt", b.size.toLong(), "text/plain", 0, t) { b.inputStream() } }
        fun token(): String = ByteArray(5).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    }
}
