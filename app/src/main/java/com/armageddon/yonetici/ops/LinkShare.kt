package com.armageddon.yonetici.ops

import com.armageddon.yonetici.data.MiniServer
import com.armageddon.yonetici.data.Req
import com.armageddon.yonetici.data.Res
import com.armageddon.yonetici.data.enc
import com.armageddon.yonetici.data.formatSize
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException
import java.io.OutputStream
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Uygulaması olmayan cihaz için: seçilen dosyalar karekoddaki adresten tarayıcıyla indirilir.
 * Adresin sonundaki rastgele parça bilinmeden hiçbir şey görünmez. Yalnız ekran açıkken çalışır.
 */
class LinkShare(private val items: List<Outgoing>, private val device: String) {
    private val key = Nearby.token()
    private val server = MiniServer(listOf(Nearby.PORT + 1), null, "yakin-link", ::serve).start()
    /** Tamamlanan indirme sayısı. */
    val taken = MutableStateFlow(0)
    fun url(ip: String) = "http://$ip:${server.port}/$key"
    fun stop() = server.stop()

    private fun serve(r: Req): Res {
        val p = r.path.trim('/').split('/')
        if (r.method != "GET" && r.method != "HEAD" || p[0] != key) return Res(404, "404".toByteArray(), "text/plain")
        val tr = r.headers["accept-language"].orEmpty().startsWith("tr", true)
        return when {
            p.size == 1 -> Res(200, page(tr).toByteArray(), "text/html; charset=utf-8", mapOf("Cache-Control" to "no-store", "Content-Security-Policy" to "default-src 'none'; style-src 'unsafe-inline'"))
            p[1] == "hepsi.zip" -> Res(200, type = "application/zip", headers = file("Armageddon.zip"), length = -1) { o -> zip(o); done(r) }
            else -> one(r, p[1].toIntOrNull()?.let { items.getOrNull(it) } ?: return Res(404, "404".toByteArray(), "text/plain"))
        }
    }
    private fun done(r: Req) { if (r.method == "GET") taken.update { it + 1 } }
    private fun file(n: String) = mapOf("Content-Disposition" to "attachment; filename=\"${n.map { if (it.code in 32..126 && it !in "\"\\") it else '_' }.joinToString("")}\"; filename*=UTF-8''${enc(n)}", "X-Content-Type-Options" to "nosniff")

    private fun one(r: Req, x: Outgoing): Res {
        // Yarıda kalan indirme kaldığı yerden sürebilsin.
        val from = Regex("bytes=(\\d+)-(\\d*)").matchEntire(r.headers["range"].orEmpty())
        val a = from?.groupValues?.get(1)?.toLongOrNull() ?: 0L; val b = from?.groupValues?.get(2)?.toLongOrNull()?.coerceAtMost(x.size - 1) ?: (x.size - 1)
        if (from != null && (a >= x.size || b < a)) return Res(416, headers = mapOf("Content-Range" to "bytes */${x.size}"))
        val n = if (from != null) b - a + 1 else x.size
        val h = file(x.name.substringAfterLast('/')) + ("Accept-Ranges" to "bytes") + if (from != null) mapOf("Content-Range" to "bytes $a-$b/${x.size}") else emptyMap()
        return Res(if (from != null) 206 else 200, type = x.type, headers = h, length = n) { o ->
            x.open().use { i ->
                var skip = a; while (skip > 0) { val k = i.skip(skip); if (k <= 0) { if (i.read() < 0) throw IOException("short"); skip-- } else skip -= k }
                var left = n; val buf = ByteArray(1 shl 17)
                while (left > 0) { val k = i.read(buf, 0, minOf(left, buf.size.toLong()).toInt()); if (k < 0) throw IOException("short"); o.write(buf, 0, k); left -= k }
            }
            o.flush(); if (b == x.size - 1) done(r)
        }
    }
    private fun zip(o: OutputStream) {
        val z = ZipOutputStream(o).apply { setLevel(Deflater.NO_COMPRESSION) }; val seen = HashSet<String>(); val b = ByteArray(1 shl 17)
        for (x in items) {
            var n = x.name; var i = 1; while (!seen.add(n)) n = x.name.substringBeforeLast('.') + " (${i++})" + x.name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
            z.putNextEntry(ZipEntry(n)); x.open().use { s -> while (true) { val k = s.read(b); if (k < 0) break; z.write(b, 0, k) } }; z.closeEntry()
        }
        z.finish()
    }
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun page(tr: Boolean): String {
        val loc = if (tr) Locale("tr") else Locale.ENGLISH; val total = formatSize(items.sumOf { it.size }, loc)
        val rows = items.withIndex().joinToString("") { (i, x) -> "<a href=\"/$key/$i\"><b>${esc(x.name)}</b><span>${formatSize(x.size, loc)}</span></a>" }
        val all = if (items.size > 1) "<a class=\"all\" href=\"/$key/hepsi.zip\">${if (tr) "Hepsini ZIP olarak indir" else "Download all as ZIP"} · $total</a>" else ""
        return """<!doctype html><html lang="${if (tr) "tr" else "en"}"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>${esc(device)}</title>
<style>:root{color-scheme:dark}*{box-sizing:border-box}body{margin:0;background:#05070d;color:#f2f5fb;font:17px/1.45 system-ui,sans-serif}main{max-width:640px;margin:0 auto;padding:36px 18px 60px}h1{font-size:23px;margin:0 0 4px}p{margin:0 0 24px;color:#93a0b8}
a{display:flex;gap:16px;align-items:center;justify-content:space-between;min-height:60px;padding:12px 18px;margin-bottom:10px;border:1px solid #1c2536;border-radius:16px;background:#0e131f;color:inherit;text-decoration:none}a:hover,a:focus-visible{border-color:#3b9bff;outline:0}b{font-weight:600;overflow-wrap:anywhere}span{color:#93a0b8;white-space:nowrap}.all{justify-content:center;background:#1478ff;border-color:#1478ff;font-weight:600}</style>
<main><h1>${esc(device)}</h1><p>${if (tr) "İndirmek için dosyaya dokun." else "Tap a file to download it."}</p>$all$rows</main></html>"""
    }
}
