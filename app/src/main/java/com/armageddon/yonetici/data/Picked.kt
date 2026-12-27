package com.armageddon.yonetici.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.IOException

/** Android'in dosya seçicisiyle seçilen belgeler. Drive, OneDrive ve Dropbox gibi uygulamaların dosyaları giriş yapmadan böyle alınıp verilir. */
object Picked {
    private class Doc(val uri: Uri, val name: String, val size: Long)
    private fun doc(c: Context, u: Uri): Doc {
        var name: String? = null; var size = 0L
        runCatching { c.contentResolver.query(u, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { q -> if (q.moveToFirst()) { name = q.getString(0); if (!q.isNull(1)) size = q.getLong(1) } } }
        val n = name?.map { if (it in "/\\:*?\"<>|" || it < ' ') '_' else it }?.joinToString("")?.trim()?.takeIf { isValidName(it) } ?: "dosya"
        val ext = if ('.' in n) "" else c.contentResolver.getType(u)?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }?.let { ".$it" }.orEmpty()
        return Doc(u, n + ext, size.coerceAtLeast(0))
    }
    /** Seçilenleri [dest] klasörüne indirir; yarım kalan dosya bırakmaz. */
    fun fetch(c: Context, uris: List<Uri>, dest: File, p: Progress) {
        Disk.mkdirs(dest); val docs = uris.map { doc(c, it) }; p.total = docs.sumOf { it.size }
        for (d in docs) {
            p.check(); p.file(d.name); val tmp = File(dest, ".${System.nanoTime()}.part")
            try {
                (c.contentResolver.openInputStream(d.uri) ?: throw IOException(d.name)).use { i -> Disk.output(tmp).use { o -> pour(i, o, p) } }
                val t = FileOps.freeName(dest, d.name); if (!Disk.rename(tmp, t)) throw IOException(t.path); p.touched += t.path
            } finally { if (tmp.exists()) Disk.delete(tmp) }
        }
    }
    /** Dosyayı seçicinin oluşturduğu boş belgeye yazar. Yarıda kalırsa bozuk belge silinir. */
    fun send(c: Context, f: File, to: Uri, p: Progress) {
        p.total = f.length(); p.file(f.name)
        try { f.inputStream().use { i -> (c.contentResolver.openOutputStream(to, "w") ?: throw IOException(f.name)).use { o -> pour(i, o, p) } } }
        catch (t: Throwable) { runCatching { DocumentsContract.deleteDocument(c.contentResolver, to) }; throw t }
    }
    private fun pour(i: java.io.InputStream, o: java.io.OutputStream, p: Progress) { val b = ByteArray(1 shl 16); while (true) { p.check(); val n = i.read(b); if (n < 0) break; o.write(b, 0, n); p.add(n.toLong()) } }
}
