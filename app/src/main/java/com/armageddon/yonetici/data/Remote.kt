package com.armageddon.yonetici.data

import android.content.Context
import jcifs.CIFSContext
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import org.apache.commons.net.util.TrustManagerUtils
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Properties
import java.util.UUID

enum class Protocol(val port: Int, val label: String, val cloud: Boolean = true) {
    SMB(445, "SMB", false), FTP(21, "FTP", false), FTPS(21, "FTPS", false),
    WEBDAV(443, "WebDAV"), GDRIVE(443, "Google Drive"), DROPBOX(443, "Dropbox"), ONEDRIVE(443, "OneDrive"), BOX(443, "Box")
}

/** Bulut hesaplarında [host] WebDAV adresidir, [password] ise yenileme anahtarı ya da uygulama şifresidir. */
data class Server(
    val id: String = UUID.randomUUID().toString(), val name: String, val protocol: Protocol, val host: String,
    val port: Int, val path: String, val user: String, val password: String,
)

/** [ext]: indirilirken ada eklenecek uzantı (Google belgeleri). [link]: tarayıcıda ya da kendi uygulamasında açılan adres. [file]: dosya olarak indirilebilir. */
data class RemoteItem(val name: String, val isDir: Boolean, val size: Long, val modified: Long, val ext: String = "", val link: String? = null, val file: Boolean = true)

class AuthException : IOException("auth")

/** Şifreleri cihazın anahtarıyla saklar. */
interface Secrets { fun encryptSecret(s: String): String; fun decryptSecret(s: String): String? }

class ServerStore(c: Context, private val vault: Secrets) {
    private val sp = c.getSharedPreferences("servers", Context.MODE_PRIVATE)
    fun list(): List<Server> = JSONArray(sp.getString("list", "[]")).let { a ->
        List(a.length()) { a.getJSONObject(it) }.map { o ->
            Server(o.getString("id"), o.getString("name"), Protocol.valueOf(o.getString("protocol")), o.getString("host"), o.getInt("port"),
                o.getString("path"), o.getString("user"), o.optString("pass").ifEmpty { null }?.let { vault.decryptSecret(it) }.orEmpty())
        }
    }
    fun get(id: String) = list().firstOrNull { it.id == id }
    @Synchronized fun save(s: Server) = write(list().filter { it.id != s.id } + s)
    @Synchronized fun remove(s: Server) = write(list().filter { it.id != s.id })
    private fun write(l: List<Server>) {
        val a = JSONArray()
        l.sortedBy { it.name.lowercase() }.forEach { s ->
            a.put(JSONObject().put("id", s.id).put("name", s.name).put("protocol", s.protocol.name).put("host", s.host).put("port", s.port)
                .put("path", s.path).put("user", s.user).put("pass", if (s.password.isEmpty()) "" else vault.encryptSecret(s.password)))
        }
        sp.edit().putString("list", a.toString()).commit()
    }
}

/** Yollar her zaman "/" ile başlar ve sunucunun kökünden sayılır. */
interface RemoteFs : Closeable {
    fun list(path: String): List<RemoteItem>
    fun download(path: String, out: OutputStream)
    fun upload(path: String, input: InputStream, size: Long)
    fun mkdir(path: String)
    fun delete(path: String, isDir: Boolean)
}

private fun checkRemoteName(n: String) { if (!isSafeRemoteName(n)) throw IOException("bad name") }
fun isSafeRemoteName(n: String) = n.isNotEmpty() && n != "." && n != ".." && n.none { it == '/' || it == '\\' || it == '\r' || it == '\n' || it == '\u0000' }

fun openRemote(s: Server): RemoteFs = if (s.protocol == Protocol.SMB) SmbFs(s) else FtpFs(s)

private class FtpFs(private val s: Server) : RemoteFs {
    private val c: FTPClient = if (s.protocol == Protocol.FTPS) FTPSClient(false).apply {
        // Sertifika telefonun güvendiği kurumlara göre denetlenir; ad uyuşmazsa bağlantı kurulmaz.
        trustManager = TrustManagerUtils.getDefaultTrustManager(null)
        isEndpointCheckingEnabled = true
    } else FTPClient()

    init {
        try {
            c.controlEncoding = "UTF-8"
            c.connectTimeout = 10_000
            c.defaultTimeout = 15_000
            c.connect(s.host, s.port)
            if (!FTPReply.isPositiveCompletion(c.replyCode)) throw IOException(c.replyString)
            c.soTimeout = 30_000
            c.setDataTimeout(java.time.Duration.ofSeconds(30))
            if (!c.login(s.user.ifEmpty { "anonymous" }, s.password)) throw AuthException()
            (c as? FTPSClient)?.apply { execPBSZ(0); execPROT("P") }
            c.enterLocalPassiveMode()
            c.setFileType(FTP.BINARY_FILE_TYPE)
        } catch (t: Throwable) { close(); throw t }
    }

    private fun ok(b: Boolean) { if (!b) throw IOException(c.replyString?.trim() ?: "FTP") }
    override fun list(path: String): List<RemoteItem> {
        val l = c.listFiles(path)
        ok(FTPReply.isPositiveCompletion(c.replyCode))
        return l.filterNotNull().filter { isSafeRemoteName(it.name) }
            .map { RemoteItem(it.name, it.isDirectory, it.size.coerceAtLeast(0), it.timestamp?.timeInMillis ?: 0) }
    }
    override fun download(path: String, out: OutputStream) = ok(c.retrieveFile(path, out))
    override fun upload(path: String, input: InputStream, size: Long) = ok(c.storeFile(path, input))
    override fun mkdir(path: String) = ok(c.makeDirectory(path))
    override fun delete(path: String, isDir: Boolean) {
        if (!isDir) return ok(c.deleteFile(path))
        list(path).forEach { delete("$path/${it.name}", it.isDir) }
        ok(c.removeDirectory(path))
    }
    override fun close() { runCatching { if (c.isConnected) { runCatching { c.logout() }; c.disconnect() } } }
}

private class SmbFs(private val s: Server) : RemoteFs {
    private val ctx: CIFSContext
    init {
        val p = Properties().apply {
            put("jcifs.smb.client.minVersion", "SMB202"); put("jcifs.smb.client.maxVersion", "SMB311")
            put("jcifs.smb.client.responseTimeout", "20000"); put("jcifs.smb.client.connTimeout", "10000"); put("jcifs.smb.client.soTimeout", "30000")
            put("jcifs.resolveOrder", "DNS")
        }
        val domain = s.user.substringBefore('\\', "")
        val base = BaseContext(PropertyConfiguration(p))
        ctx = if (s.user.isEmpty()) base.withGuestCrendentials()
        else base.withCredentials(NtlmPasswordAuthenticator(domain.ifEmpty { null }, s.user.substringAfter('\\'), s.password))
    }
    private fun f(path: String, dir: Boolean): SmbFile {
        val clean = path.split('/').filter { it.isNotEmpty() }.joinToString("/")
        return SmbFile("smb://${s.host}:${s.port}/" + clean + if (dir && clean.isNotEmpty()) "/" else "", ctx)
    }
    private inline fun <T> auth(b: () -> T): T = try { b() } catch (e: jcifs.smb.SmbAuthException) { throw AuthException() }

    override fun list(path: String): List<RemoteItem> = auth {
        f(path, true).use { d ->
            d.listFiles().mapNotNull { x ->
                x.use {
                    val n = it.name.trimEnd('/')
                    if (!isSafeRemoteName(n) || (path == "/" && n.endsWith("$"))) null
                    else if (path == "/") RemoteItem(n, true, 0, 0)
                    else RemoteItem(n, it.isDirectory, if (it.isDirectory) 0 else it.length(), it.lastModified())
                }
            }
        }
    }
    override fun download(path: String, out: OutputStream) { auth { f(path, false).use { x -> x.inputStream.use { it.copyTo(out, 1 shl 16) } } } }
    override fun upload(path: String, input: InputStream, size: Long) { auth { f(path, false).use { x -> x.outputStream.use { input.copyTo(it, 1 shl 16) } } } }
    override fun mkdir(path: String) { auth { f(path, true).use { it.mkdir() } } }
    override fun delete(path: String, isDir: Boolean) { auth { f(path, isDir).use { it.delete() } } }
    override fun close() { runCatching { ctx.close() } }
}

object RemoteOps {
    fun join(dir: String, name: String): String { checkRemoteName(name); return dir.trimEnd('/') + "/" + name }

    private class CountIn(private val i: InputStream, private val p: Progress) : InputStream() {
        override fun read(): Int { val r = i.read(); if (r >= 0) p.add(1); return r }
        override fun read(b: ByteArray, off: Int, len: Int): Int { p.check(); val n = i.read(b, off, len); if (n > 0) p.add(n.toLong()); return n }
    }
    private class CountOut(private val o: OutputStream, private val p: Progress) : OutputStream() {
        override fun write(b: Int) { o.write(b); p.add(1) }
        override fun write(b: ByteArray, off: Int, len: Int) { p.check(); o.write(b, off, len); p.add(len.toLong()) }
    }

    /** Dosya olarak indirilemeyen (Google Formlar gibi) öğeler atlanır; kaç tane oldukları döner. */
    fun download(fs: RemoteFs, dir: String, items: List<RemoteItem>, dest: File, p: Progress): Int {
        Disk.mkdirs(dest)
        p.total = items.filter { !it.isDir }.sumOf { it.size }
        return items.sumOf { get(fs, join(dir, it.name), it, dest, p) }
    }
    private fun get(fs: RemoteFs, path: String, item: RemoteItem, dest: File, p: Progress): Int {
        p.check(); p.file(item.name)
        if (!item.isDir && !item.file) return 1
        if (item.isDir) {
            val d = FileOps.freeName(dest, item.name, true)
            if (!Disk.mkdirs(d)) throw IOException(d.path)
            val kids = fs.list(path)
            p.total += kids.filter { !it.isDir }.sumOf { it.size }
            return kids.sumOf { get(fs, join(path, it.name), it, d, p) }
        }
        val tmp = File(dest, ".${System.nanoTime()}.part")
        try {
            Disk.output(tmp).use { fs.download(path, CountOut(it, p)) }
            val t = FileOps.freeName(dest, if (item.ext.isEmpty() || item.name.endsWith(item.ext, true)) item.name else item.name + item.ext)
            if (!Disk.rename(tmp, t)) throw IOException(t.path)
            if (item.modified > 0) t.setLastModified(item.modified)
            p.touched += t.path
        } finally { if (tmp.exists()) Disk.delete(tmp) }
        return 0
    }

    fun upload(fs: RemoteFs, files: List<File>, dir: String, p: Progress) {
        p.total = files.sumOf { FileOps.sizeOf(it) }
        put(fs, files, dir, fs.list(dir).map { it.name }.toMutableSet(), p)
    }
    /** [taken] içinde olmayan ad: "x.txt" → "x (1).txt". Seçilen ad listeye eklenir. */
    fun free(name: String, isDir: Boolean, taken: MutableSet<String>): String {
        var n = name; var i = 1
        while (n in taken) n = if (isDir || '.' !in name) "$name (${i++})" else "${name.substringBeforeLast('.')} (${i++}).${name.substringAfterLast('.')}"
        return n.also { taken += it }
    }
    /** Dosyalar telefona inmeden bulutun içinde kopyalanır ya da taşınır. Hedefte aynı ad varsa numara eklenir. */
    fun arrange(fs: RemoteFs, from: String, items: List<RemoteItem>, to: String, cut: Boolean, p: Progress) {
        fs as Arranges; if (cut && from == to) return
        val taken = fs.list(to).mapTo(HashSet()) { it.name }; p.total = items.size.toLong()
        for (x in items) {
            p.check(); p.file(x.name); val path = join(from, x.name); val name = free(x.name, x.isDir, taken)
            if (cut) { fs.move(path, to, name); p.add(1) } else fs.copy(path, x.isDir, to, name, p)
        }
    }
    /** Sunucuda aynı adlı dosya varsa üzerine yazmaz, yanına yeni adla koyar. */
    private fun put(fs: RemoteFs, files: List<File>, dir: String, taken: MutableSet<String>, p: Progress) {
        for (f in files) {
            p.check(); p.file(f.name)
            val path = join(dir, free(f.name, f.isDirectory, taken))
            if (f.isDirectory) { fs.mkdir(path); put(fs, f.listFiles()?.toList().orEmpty(), path, mutableSetOf(), p) }
            else f.inputStream().buffered().use { fs.upload(path, CountIn(it, p), f.length()) }
        }
    }
}
