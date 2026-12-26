package com.armageddon.yonetici.data

import me.zhanghai.android.libarchive.Archive
import me.zhanghai.android.libarchive.ArchiveEntry
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.charset.Charset

data class ArcEntry(val path: String, val isDir: Boolean, val size: Long, val modified: Long) {
    val name get() = path.substringAfterLast('/')
}
class ArcListing(val entries: List<ArcEntry>, val encrypted: Boolean)

class PasswordNeeded : IOException("password needed")
class WrongPassword : IOException("wrong password")
class LockedRar : IOException("encrypted rar")

/** ZIP, RAR, 7z ve TAR ailesini tek biçimde okur. Yollar "/" ile ayrılır ve sonda "/" olmaz. */
object Archives {
    private val exts = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "tbz2", "xz", "txz", "cbz", "cbr", "jar")
    fun canOpen(name: String) = extOf(name) in exts

    private fun isRar(f: File) = extOf(f.name) in setOf("rar", "cbr")
    /** Parola kullanmayan tür (TAR ve benzerleri). */
    fun noKey(f: File) = !isRar(f) && extOf(f.name) !in setOf("zip", "cbz", "jar", "7z")

    private fun clean(p: String) = p.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }.joinToString("/")

    fun list(f: File, password: String? = null): ArcListing = when (extOf(f.name)) {
        "zip", "cbz", "jar" -> zip(f, password) { z -> ArcListing(z.fileHeaders.map { ArcEntry(clean(it.fileName), it.isDirectory, it.uncompressedSize.coerceAtLeast(0), it.lastModifiedTimeEpoch) }.filter { it.path.isNotEmpty() }, z.isEncrypted) }
        "7z" -> seven(f, password) { z ->
            val l = z.entries.map { ArcEntry(clean(it.name.orEmpty()), it.isDirectory, it.size, if (it.hasLastModifiedDate) it.lastModifiedDate.time else 0) }
            val locked = try { z.entries.firstOrNull { it.hasStream() && it.size > 0 }?.let { z.getInputStream(it).use { s -> s.read() } }; false } catch (e: PasswordRequiredException) { true } catch (e: IOException) { password != null }
            ArcListing(l.filter { it.path.isNotEmpty() }, locked)
        }
        else -> { val out = ArrayList<ArcEntry>(); var enc = false; native(f, password, false, { e, locked -> out += e; enc = enc || locked; false }, { _, _ -> }); ArcListing(out, enc || (isRar(f) && !password.isNullOrEmpty())) }
    }

    /** İstenen dosyaları arşivdeki sırayla okur. */
    fun read(f: File, password: String?, wanted: (ArcEntry) -> Boolean, sink: (ArcEntry, InputStream) -> Unit) {
        when (extOf(f.name)) {
            "zip", "cbz", "jar" -> zip(f, password) { z ->
                for (h in z.fileHeaders) {
                    val e = ArcEntry(clean(h.fileName), h.isDirectory, h.uncompressedSize.coerceAtLeast(0), h.lastModifiedTimeEpoch)
                    if (e.isDir || !wanted(e)) continue
                    if (h.isEncrypted && password.isNullOrEmpty()) throw PasswordNeeded()
                    z.getInputStream(h).use { sink(e, it) }
                }
            }
            "7z" -> seven(f, password) { z ->
                for (h in z.entries) {
                    val e = ArcEntry(clean(h.name.orEmpty()), h.isDirectory, h.size, if (h.hasLastModifiedDate) h.lastModifiedDate.time else 0)
                    if (!e.isDir && wanted(e)) z.getInputStream(h).use { sink(e, it) }
                }
            }
            else -> native(f, password, true, { e, locked -> val w = !e.isDir && wanted(e); if (w && locked) throw if (isRar(f) && password.isNullOrEmpty()) PasswordNeeded() else LockedRar(); w }, sink)
        }
    }

    private fun <T> zip(f: File, password: String?, block: (ZipFile) -> T): T {
        fun open(cs: Charset) = ZipFile(f, password?.toCharArray()).apply { charset = cs }
        var z = open(Charsets.UTF_8)
        try {
            // Eski Windows araçları dosya adlarını Türkçe kod sayfasıyla yazar; UTF-8 olarak okunamayan ad bunu ele verir.
            if (z.fileHeaders.any { it.fileName.contains('\uFFFD') }) { z.close(); z = open(runCatching { Charset.forName("IBM857") }.getOrDefault(Charsets.ISO_8859_1)) }
            return block(z)
        } catch (e: ZipException) {
            throw if (e.type == ZipException.Type.WRONG_PASSWORD) (if (password.isNullOrEmpty()) PasswordNeeded() else WrongPassword()) else e
        } catch (e: IOException) {
            throw if ((e.cause as? ZipException)?.type == ZipException.Type.WRONG_PASSWORD) WrongPassword() else e
        } finally { z.close() }
    }

    private fun <T> seven(f: File, password: String?, block: (SevenZFile) -> T): T {
        RandomAccessFile(f, "r").use { r ->
            try {
                return SevenZFile.builder().setSeekableByteChannel(r.channel).setMaxMemoryLimitKiB(192 * 1024)
                    .apply { if (!password.isNullOrEmpty()) setPassword(password.toCharArray()) }.get().use(block)
            } catch (e: PasswordRequiredException) { throw PasswordNeeded() } catch (e: SinkFailed) { throw e.real } catch (e: java.util.concurrent.CancellationException) { throw e } catch (e: IOException) {
                // 7z yanlış şifreyi ayrıca bildirmez; çözülen veri bozuk çıkar.
                throw if (!password.isNullOrEmpty()) WrongPassword() else e
            } catch (e: RuntimeException) { throw if (!password.isNullOrEmpty()) WrongPassword() else IOException(e) }
        }
    }

    private class SinkFailed(val real: IOException) : IOException(real)

    private fun native(f: File, password: String?, exact: Boolean, wanted: (ArcEntry, Boolean) -> Boolean, sink: (ArcEntry, InputStream) -> Unit) {
        val single = extOf(f.name) in setOf("gz", "bz2", "xz") && extOf(f.nameWithoutExtension) != "tar"
        // Şifreli RAR okunurken çözülür; libarchive onu şifresiz görür.
        val key = if (isRar(f) && !password.isNullOrEmpty()) RarKey.open(f, password, exact) else null
        val a = Archive.readNew(); var nth = -1
        try {
            Archive.setCharset(a, "UTF-8".toByteArray())
            Archive.readSupportFilterAll(a)
            if (single) Archive.readSupportFormatRaw(a) else Archive.readSupportFormatAll(a)
            if (key == null) Archive.readOpenFileName(a, f.path.toByteArray(), 64 * 1024)
            else {
                var pos = 0L; val buf = ByteBuffer.allocateDirect(64 * 1024)
                fun <T> guard(b: () -> T): T = try { b() } catch (e: IOException) { throw me.zhanghai.android.libarchive.ArchiveException(Archive.ERRNO_FATAL, e.message) }
                Archive.readSetReadCallback<Any?>(a) { _, _ -> guard { val b = key.read(pos, buf.capacity()); pos += b.size; buf.clear(); buf.put(b); buf.flip(); if (b.isEmpty()) null else buf } }
                Archive.readSetSkipCallback<Any?>(a) { _, _, n -> val m = minOf(n, key.length - pos).coerceAtLeast(0); pos += m; m }
                Archive.readSetCallbackData<Any?>(a, null); Archive.readOpen1(a)
            }
            while (true) {
                val h = try { Archive.readNextHeader(a) } catch (e: me.zhanghai.android.libarchive.ArchiveException) {
                    if (Archive.readHasEncryptedEntries(a) > 0 || e.message.orEmpty().contains("ncrypt")) throw if (isRar(f) && key == null) PasswordNeeded() else LockedRar()
                    throw e
                }
                if (h == 0L) break
                nth++
                val name = if (single) f.nameWithoutExtension else ArchiveEntry.pathnameUtf8(h) ?: ArchiveEntry.pathname(h)?.let { String(it) } ?: continue
                val dir = ArchiveEntry.filetype(h) == 0x4000
                val e = ArcEntry(clean(name), dir, if (ArchiveEntry.sizeIsSet(h)) ArchiveEntry.size(h) else 0, ArchiveEntry.mtime(h) * 1000)
                if (e.path.isNotEmpty() && wanted(e, ArchiveEntry.isEncrypted(h))) {
                    val sum = key?.sums?.getOrNull(nth); val i = Data(a)
                    try { sink(e, if (sum == null) i else Checked(i, sum)) }
                    // Eski RAR yanlış parolayı bildirmez; çözülen veri bozuk çıkar.
                    catch (x: me.zhanghai.android.libarchive.ArchiveException) { throw if (key != null) WrongPassword() else x }
                }
            }
        } finally { Archive.free(a); key?.close() }
    }

    /** Sona gelince içeriğin özetini doğrular. */
    private class Checked(private val i: InputStream, private val sum: RarKey.Sum) : InputStream() {
        private val crc = java.util.zip.CRC32(); private var ended = false
        private fun end() { if (!ended) { ended = true; if (!RarKey.matches(sum, crc.value.toInt())) throw IOException("rar crc") } }
        override fun read(): Int { val b = ByteArray(1); return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xff }
        override fun read(b: ByteArray, off: Int, len: Int): Int { val n = i.read(b, off, len); if (n > 0) crc.update(b, off, n) else if (n < 0) end(); return n }
    }

    private class Data(private val a: Long) : InputStream() {
        private val buf: ByteBuffer = ByteBuffer.allocateDirect(128 * 1024).apply { limit(0) }
        private fun fill(): Boolean {
            if (buf.hasRemaining()) return true
            buf.clear(); Archive.readData(a, buf); buf.flip()
            return buf.hasRemaining()
        }
        override fun read(): Int = if (fill()) buf.get().toInt() and 0xff else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (!fill()) return -1
            val n = minOf(len, buf.remaining()); buf.get(b, off, n); return n
        }
    }

    /**
     * Arşivi [dest] içine çıkarır. [picks] boşsa hepsi, değilse seçilen dosya ve klasörler.
     * [base] arşivde açık olan klasördür; yollar oradan başlar. Var olan dosyanın üzerine yazmaz.
     */
    fun extract(f: File, password: String?, dest: File, picks: Set<String>, base: String, p: Progress): Int {
        fun chosen(e: ArcEntry) = picks.isEmpty() || picks.any { e.path == it || e.path.startsWith("$it/") }
        val all = list(f, password)
        if (all.encrypted && password.isNullOrEmpty() && !noKey(f)) throw PasswordNeeded()
        val mine = all.entries.filter(::chosen)
        p.total = mine.sumOf { it.size }
        FileOps.ensureSpace(if (dest.exists()) dest else dest.parentFile!!, p.total)
        // Yarıda kalırsa bu işte açılan boş klasörler geride bırakılmaz.
        val made = ArrayList<File>()
        fun mk(d: File) {
            if (d.isDirectory) return
            d.parentFile?.let { if (!it.isDirectory) mk(it) }
            if (!Disk.mkdirs(d)) throw IOException(d.path)
            made += d
        }
        mk(dest)
        val prefix = if (base.isEmpty()) "" else "$base/"
        val tops = HashMap<String, String>()
        val root = dest.canonicalPath + File.separator

        fun place(e: ArcEntry): File {
            val parts = e.path.removePrefix(prefix).split('/')
            // Arşivdeki "../" yolları hedef klasörün dışına yazamaz.
            if (parts.any { it == ".." }) throw IOException("unsafe entry: ${e.path}")
            val safe = parts.map { s -> s.map { if (it in "\\:*?\"<>|" || it < ' ') '_' else it }.joinToString("").trim().ifEmpty { "_" } }
            val top = tops.getOrPut(safe[0]) { FileOps.freeName(dest, safe[0], e.isDir || safe.size > 1).name }
            val out = File(dest, (listOf(top) + safe.drop(1)).joinToString("/"))
            if (!out.canonicalPath.startsWith(root)) throw IOException("unsafe entry: ${e.path}")
            return out
        }
        var n = 0
        try { for (e in mine) if (e.isDir) { p.check(); mk(place(e)) }
            read(f, password, { chosen(it) }) { e, i ->
            try {
                p.check()
                val out = place(e)
                val parent = out.parentFile!!
                mk(parent)
                val t = if (out.exists()) FileOps.freeName(parent, out.name) else out
                p.file(out.name)
                write(i, t, e, p)
                n++
            } catch (x: IOException) { throw if (x is NoSpaceException || x is NeedUsbAccess) SinkFailed(x) else x }
        } } catch (x: Throwable) {
            made.asReversed().forEach { if (it.list()?.isEmpty() == true) runCatching { Disk.delete(it) } }
            throw if (x is SinkFailed) x.real else x
        }
        return n
    }

    private fun write(i: InputStream, t: File, e: ArcEntry, p: Progress) {
        var done = 0L
        try {
            Disk.output(t).use { o ->
                val b = ByteArray(1 shl 16)
                while (true) {
                    p.check()
                    val n = i.read(b)
                    if (n < 0) break
                    o.write(b, 0, n); done += n; p.add(n.toLong())
                    // Boyutunu olduğundan küçük bildiren arşiv diski dolduramaz.
                    if (e.size in 1 until done) throw IOException("bad size: ${e.path}")
                }
            }
        } catch (x: Throwable) { Disk.delete(t); throw x }
        if (e.modified > 0) t.setLastModified(e.modified)
        p.touched += t.path
    }

    /** Tek dosyayı görüntülemek için geçici klasöre açar. */
    fun peek(f: File, password: String?, entry: String, dir: File, p: Progress): File {
        val name = entry.substringAfterLast('/')
        val out = File(File(dir, Integer.toHexString((f.path + entry).hashCode())).apply { mkdirs() }, name)
        if (out.name != name || name == "..") throw IOException(name)
        var found = false
        read(f, password, { !found && it.path == entry }) { e, i -> found = true; p.total = e.size; p.file(name); write(i, out, e, p) }
        if (!found) throw IOException(entry)
        return out
    }
}
