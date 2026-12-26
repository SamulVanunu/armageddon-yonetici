package com.armageddon.yonetici.data

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.cert.X509Certificate
import java.util.concurrent.Semaphore
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket

/** Yakındaki cihazlarla konuşmaya yetecek kadar küçük bir HTTP/1.1. İnternet için değil, yalnız yerel ağ için. */
class HttpBad(val code: Int, message: String) : IOException(message)

/** Tamponlu okuyucu: hem satır hem ham veri okur. */
class Wire(private val i: InputStream) {
    private val buf = ByteArray(1 shl 16)
    private var at = 0
    private var end = 0
    private fun fill(): Boolean { at = 0; end = 0; val n = i.read(buf); if (n > 0) end = n; return n > 0 }
    fun read(): Int = if (at < end || fill()) buf[at++].toInt() and 255 else -1
    fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        if (at >= end && !fill()) return -1
        val n = minOf(len, end - at); System.arraycopy(buf, at, b, off, n); at += n; return n
    }
    /** Karşı taraf bağlantıyı kapattı mı? Okuma süresi kısa ayarlanmışken çağrılır; gelen veri kaybolmaz. */
    fun closed(): Boolean = if (at < end) false else try { !fill() } catch (e: SocketTimeoutException) { false }
    fun line(): String? {
        val o = ByteArrayOutputStream(64)
        while (true) {
            val c = read()
            if (c < 0) return if (o.size() == 0) null else throw EOFException()
            if (c == '\n'.code) return o.toString("UTF-8").trimEnd('\r')
            o.write(c); if (o.size() > 16_384) throw HttpBad(431, "header")
        }
    }
    fun headers(): Map<String, String> {
        val m = HashMap<String, String>()
        while (true) {
            val l = line() ?: throw EOFException()
            if (l.isEmpty()) return m
            if (m.size > 100) throw HttpBad(431, "headers")
            val c = l.indexOf(':'); if (c > 0) m[l.substring(0, c).trim().lowercase()] = l.substring(c + 1).trim()
        }
    }
    fun body(h: Map<String, String>, untilClose: Boolean): InputStream = when {
        h["transfer-encoding"]?.contains("chunked", true) == true -> Chunked(this)
        h["content-length"] != null -> Fixed(this, h["content-length"]!!.toLongOrNull()?.takeIf { it >= 0 } ?: throw HttpBad(400, "length"))
        untilClose -> Fixed(this, Long.MAX_VALUE, false)
        else -> Fixed(this, 0)
    }
}

private class Fixed(private val w: Wire, private var left: Long, private val strict: Boolean = true) : InputStream() {
    override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 255 }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (left <= 0) return -1
        val n = w.read(b, off, minOf(len.toLong(), left).toInt())
        if (n < 0) { if (strict) throw EOFException(); left = 0; return -1 }
        left -= n; return n
    }
}
private class Chunked(private val w: Wire) : InputStream() {
    private var left = 0L
    private var done = false
    private var first = true
    override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 255 }
    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (done) return -1
        if (left == 0L) {
            if (!first && w.line() != "") throw IOException("chunk")
            first = false
            left = (w.line() ?: throw EOFException()).substringBefore(';').trim().toLongOrNull(16)?.takeIf { it >= 0 } ?: throw IOException("chunk")
            if (left == 0L) { while ((w.line() ?: throw EOFException()).isNotEmpty()) Unit; done = true; return -1 }
        }
        val n = w.read(b, off, minOf(len.toLong(), left).toInt()); if (n < 0) throw EOFException()
        left -= n; return n
    }
}

/** Gövdeyi belleğe okur; sınırı aşan istek reddedilir. */
fun InputStream.upTo(max: Int): ByteArray {
    val o = ByteArrayOutputStream(); val b = ByteArray(16_384)
    while (true) { val n = read(b); if (n < 0) return o.toByteArray(); o.write(b, 0, n); if (o.size() > max) throw HttpBad(413, "too big") }
}

class Req(
    val method: String, val path: String, val query: Map<String, String>, val headers: Map<String, String>, val body: InputStream,
    val ip: String, val cert: X509Certificate?, private val socket: Socket, private val wire: Wire,
) {
    /** Uzun beklerken karşı tarafın vazgeçtiğini anlamak için en çok [ms] bekler. */
    fun gone(ms: Int): Boolean { val old = socket.soTimeout; return try { socket.soTimeout = ms; wire.closed() } catch (e: IOException) { true } finally { runCatching { socket.soTimeout = old } } }
    fun timeout(ms: Int) { socket.soTimeout = ms }
}
class Res(val code: Int, val bytes: ByteArray = ByteArray(0), val type: String = "application/json; charset=utf-8", val headers: Map<String, String> = emptyMap(), val length: Long = bytes.size.toLong(), val write: ((OutputStream) -> Unit)? = null)

fun parseQuery(q: String): Map<String, String> = q.split('&').filter { it.isNotEmpty() }.associate { p -> dec(p.substringBefore('=')) to dec(p.substringAfter('=', "")) }
private fun dec(s: String) = runCatching { URLDecoder.decode(s, "UTF-8") }.getOrDefault(s)
fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

/** [ssl] doluysa HTTPS konuşur ve karşı taraftan da sertifika ister. */
class MiniServer(ports: List<Int>, private val ssl: SSLContext?, private val name: String, private val handle: (Req) -> Res) {
    private val server: ServerSocket = open(ports)
    val port: Int get() = server.localPort
    private val room = Semaphore(32)
    private val open = java.util.Collections.synchronizedSet(HashSet<Socket>())

    private fun open(ports: List<Int>): ServerSocket {
        for (p in ports + 0) { val s = ServerSocket().apply { reuseAddress = true }; try { s.bind(InetSocketAddress(p), 32); return s } catch (e: IOException) { runCatching { s.close() }; if (p == 0) throw e } }
        throw IOException("port")
    }
    fun start() = apply {
        Thread({
            while (!server.isClosed) {
                val s = try { server.accept() } catch (e: IOException) { break }
                if (!room.tryAcquire()) { runCatching { s.close() }; continue }
                open += s
                Thread({ try { serve(s) } catch (_: Throwable) {} finally { runCatching { s.close() }; open -= s; room.release() } }, "$name-istek").start()
            }
        }, name).start()
    }
    fun stop() { runCatching { server.close() }; synchronized(open) { open.toList() }.forEach { runCatching { it.close() } } }

    private fun serve(raw: Socket) {
        raw.soTimeout = 15_000; raw.tcpNoDelay = true
        val ip = raw.inetAddress.hostAddress.orEmpty().substringBefore('%')
        val s: Socket = if (ssl == null) raw else (ssl.socketFactory.createSocket(raw, ip, raw.port, true) as SSLSocket).apply { useClientMode = false; wantClientAuth = true; startHandshake() }
        val cert = (s as? SSLSocket)?.let { runCatching { it.session.peerCertificates.firstOrNull() as? X509Certificate }.getOrNull() }
        val w = Wire(s.getInputStream()); val o = s.getOutputStream().buffered(1 shl 16)
        repeat(200) {
            val top = w.line() ?: return
            val p = top.split(' '); if (p.size < 3 || !p[2].startsWith("HTTP/1.")) return
            val h = w.headers()
            if (h["expect"]?.equals("100-continue", true) == true) { o.write("HTTP/1.1 100 Continue\r\n\r\n".toByteArray()); o.flush() }
            val body = w.body(h, false)
            val r = try { handle(Req(p[0], p[1].substringBefore('?'), parseQuery(p[1].substringAfter('?', "")), h, body, ip, cert, s, w)) }
                catch (e: HttpBad) { Res(e.code, "{\"message\":\"${e.message}\"}".toByteArray()) }
            // Gövdesi bitmemiş isteğin ardından aynı bağlantı kullanılamaz.
            val clean = runCatching { val b = ByteArray(8192); var n = 0; while (n < 1 shl 18) { val k = body.read(b); if (k < 0) return@runCatching true; n += k }; false }.getOrDefault(false)
            val keep = clean && h["connection"]?.equals("close", true) != true && p[2] == "HTTP/1.1"
            val head = StringBuilder("HTTP/1.1 ${r.code} ${if (r.code < 400) "OK" else "Error"}\r\n")
            if (r.code != 204) { if (r.length >= 0) head.append("Content-Length: ${r.length}\r\n") else head.append("Transfer-Encoding: chunked\r\n"); if (r.length != 0L) head.append("Content-Type: ${r.type}\r\n") }
            r.headers.forEach { (k, v) -> head.append("$k: $v\r\n") }
            head.append(if (keep) "Connection: keep-alive\r\n\r\n" else "Connection: close\r\n\r\n")
            o.write(head.toString().toByteArray())
            if (r.code != 204 && p[0] != "HEAD") when {
                r.write == null -> o.write(r.bytes)
                r.length >= 0 -> r.write.invoke(o)
                else -> { val c = ChunkedOut(o); r.write.invoke(c); c.finish() }
            }
            o.flush()
            if (!keep) return
        }
    }
}
private class ChunkedOut(private val o: OutputStream) : OutputStream() {
    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
    override fun write(b: ByteArray, off: Int, len: Int) { if (len == 0) return; o.write((Integer.toHexString(len) + "\r\n").toByteArray()); o.write(b, off, len); o.write("\r\n".toByteArray()) }
    override fun flush() = o.flush()
    fun finish() { o.write("0\r\n\r\n".toByteArray()) }
}

class Answer(val code: Int, val body: ByteArray, val cert: X509Certificate?)

/** Tek istek gönderir. [trust] sertifikayı istek yola çıkmadan önce denetler; yanlış cihaza hiçbir şey gitmez. */
fun httpCall(
    host: String, port: Int, ssl: SSLContext?, method: String, path: String, json: ByteArray? = null, length: Long = -1, write: ((OutputStream) -> Unit)? = null,
    connectMs: Int = 4000, readMs: Int = 10_000, trust: (X509Certificate) -> Boolean = { true }, onSocket: (Socket) -> Unit = {},
): Answer {
    val raw = Socket()
    try {
        onSocket(raw)
        raw.tcpNoDelay = true; raw.connect(InetSocketAddress(host, port), connectMs); raw.soTimeout = readMs
        val s: Socket = if (ssl == null) raw else (ssl.socketFactory.createSocket(raw, host, port, true) as SSLSocket).apply { useClientMode = true; startHandshake() }
        val cert = (s as? SSLSocket)?.session?.peerCertificates?.firstOrNull() as? X509Certificate
        if (cert != null && !trust(cert)) throw WrongPeer()
        val o = s.getOutputStream().buffered(1 shl 16); val w = Wire(s.getInputStream())
        val n = if (write != null) length else (json?.size ?: 0).toLong()
        o.write(("$method $path HTTP/1.1\r\nHost: $host:$port\r\nConnection: close\r\nContent-Length: $n\r\n" + (if (json != null) "Content-Type: application/json\r\n" else if (write != null) "Content-Type: application/octet-stream\r\n" else "") + "\r\n").toByteArray())
        var broken: IOException? = null
        // Alıcı dosyanın ortasında "hayır" derse yazma yarıda kesilir; asıl neden yanıttadır.
        try { if (write != null) write(o) else if (json != null) o.write(json); o.flush() } catch (e: IOException) { broken = e }
        val top = try { w.line() } catch (e: IOException) { throw broken ?: e } ?: throw broken ?: EOFException()
        val code = top.split(' ').getOrNull(1)?.toIntOrNull() ?: throw IOException("http")
        val h = w.headers()
        return Answer(code, if (code == 204) ByteArray(0) else w.body(h, true).upTo(4 shl 20), cert)
    } finally { runCatching { raw.close() } }
}
class WrongPeer : IOException("wrong peer")
