package com.armageddon.yonetici.data

import android.content.ContentResolver
import android.content.Context
import android.os.Build
import android.os.CancellationSignal
import java.io.IOException
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns as F

enum class Category { IMAGES, VIDEOS, AUDIO, DOCS, DOWNLOADS, ZIP, APK, LARGE, RECENT }

data class Usage(val images: Long, val videos: Long, val audio: Long, val docs: Long, val other: Long) {
    val sum get() = images + videos + audio + docs + other
}

/** Android'in hazır dosya dizinini sorgular; bütün diski gezmeden saniyeden kısa sürer. */
class MediaIndex(private val c: Context) {
    private val uri = MediaStore.Files.getContentUri("external")

    private fun extClause(exts: Set<String>) =
        "(" + exts.joinToString(" OR ") { "${F.DATA} LIKE ?" } + ")" to exts.map { "%.$it" }

    fun query(cat: Category, limit: Int = 5000): List<FileItem> = queryInternal(cat, limit, null, false)

    /** User-visible category screens must distinguish empty, failed and timed-out queries. */
    suspend fun queryVisible(cat: Category, limit: Int = 5000): List<FileItem> = CategoryQueries.run { signal ->
        queryInternal(cat, limit, signal, true)
    }

    private fun queryInternal(cat: Category, limit: Int, signal: CancellationSignal?, strict: Boolean): List<FileItem> {
        signal?.throwIfCanceled()
        var order = "${F.DATE_MODIFIED} DESC"
        var max = limit
        val (where, args) = when (cat) {
            Category.IMAGES -> "${F.MEDIA_TYPE}=${F.MEDIA_TYPE_IMAGE}" to emptyList()
            Category.VIDEOS -> "${F.MEDIA_TYPE}=${F.MEDIA_TYPE_VIDEO}" to emptyList()
            Category.AUDIO -> "${F.MEDIA_TYPE}=${F.MEDIA_TYPE_AUDIO}" to emptyList()
            Category.DOCS -> extClause(docExt)
            Category.ZIP -> extClause(zipExt)
            Category.APK -> extClause(setOf("apk") + Backup.bundleExt)
            Category.DOWNLOADS -> "${F.DATA} LIKE ?" to listOf("%/Download/%")
            Category.LARGE -> { order = "${F.SIZE} DESC"; max = minOf(limit, 200); "${F.SIZE}>?" to listOf("1000000") }
            Category.RECENT -> { max = minOf(limit, 200); "${F.SIZE}>?" to listOf("0") }
        }
        val out = run(where, args, order, max, signal, strict)
        if (Build.VERSION.SDK_INT >= 29 || removable.isEmpty()) return out
        // Eski Android'de USB dosyaları dizine girmeyebilir. Üst klasörler kısa süre elle taranır.
        val seen = out.mapTo(HashSet()) { it.path }
        val extra = scan(cat, signal).filter { it.path !in seen }
        val all = out + extra
        return (if (cat == Category.LARGE) all.sortedByDescending { it.size } else all.sortedByDescending { it.modified }).take(max)
    }

    /** Takılı USB ve SD kartların kökleri. */
    @Volatile var removable: List<String> = emptyList()

    private fun scan(cat: Category, signal: CancellationSignal? = null): List<FileItem> {
        fun fits(f: java.io.File) = when (cat) {
            Category.IMAGES -> kindOf(f.name) == Kind.IMAGE
            Category.VIDEOS -> kindOf(f.name) == Kind.VIDEO
            Category.AUDIO -> kindOf(f.name) == Kind.AUDIO
            Category.DOCS -> extOf(f.name) in docExt
            Category.ZIP -> extOf(f.name) in zipExt
            Category.APK -> kindOf(f.name) == Kind.APK
            Category.LARGE -> f.length() > 1_000_000
            Category.DOWNLOADS -> f.path.contains("/Download/")
            Category.RECENT -> f.length() > 0
        }
        val until = System.nanoTime() + 3_000_000_000
        val out = ArrayList<FileItem>()
        for (r in removable) for (f in java.io.File(r).walkTopDown().maxDepth(6).onEnter { !it.name.startsWith(".") && it.name != "Android" }) {
            signal?.throwIfCanceled()
            if (System.nanoTime() > until || out.size >= 3000) return out
            if (f.isFile && !f.name.startsWith(".") && fits(f)) out += FileItem.from(f)
        }
        return out
    }

    fun all(minSize: Long): List<FileItem> = run("${F.SIZE}>=?", listOf(minSize.toString()), "${F.SIZE} DESC", 100_000)

    private fun run(where: String, args: List<String>, order: String, limit: Int, signal: CancellationSignal? = null, strict: Boolean = false): List<FileItem> {
        val out = ArrayList<FileItem>()
        val b = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, where)
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args.toTypedArray())
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, order)
        }
        val attempt = runCatching {
            signal?.throwIfCanceled()
            val cols = arrayOf(F.DATA, F.SIZE, F.DATE_MODIFIED)
            val cursor = if (Build.VERSION.SDK_INT >= 26) c.contentResolver.query(uri, cols, b, signal)
                else c.contentResolver.query(uri, cols, where, args.toTypedArray(), order, signal)
            if (cursor == null && strict) throw IOException("MediaStore query returned no cursor")
            cursor?.use { q ->
                while (out.size < limit) {
                    signal?.throwIfCanceled()
                    if (!q.moveToNext()) break
                    val path = q.getString(0) ?: continue
                    // Gizli albümdekiler son dosyalarda ve büyük dosyalarda görünmesin.
                    if (path.contains("/.") || hiddenByXiaomi(path)) continue
                    val f = java.io.File(path)
                    // Dizin bazen geriden gelir; silinmiş dosyaları gösterme.
                    if (!f.isFile) continue
                    out += FileItem(path, f.name, false, q.getLong(1).takeIf { it > 0 } ?: f.length(), q.getLong(2) * 1000)
                }
            }
        }
        if (strict) attempt.getOrThrow()
        return out
    }

    /**
     * Dosyaları tek tek gezerek sayar. İkinci sonuç, Android dizininin henüz bilmediği yeni dosyalardır.
     * Bütün dosyalara erişim yoksa ([limited]) dizindeki sayılarla yetinir.
     */
    fun measure(root: String, limited: Boolean = false): Pair<Usage, List<String>> {
        if (limited) return usage(root) to emptyList()
        val known = HashSet<String>()
        runCatching { c.contentResolver.query(uri, arrayOf(F.DATA), "${F.DATA} LIKE ? AND ${F.DATE_MODIFIED}>?", arrayOf("$root/%", (System.currentTimeMillis() / 1000 - 60 * 86_400).toString()), null)?.use { q -> while (q.moveToNext()) q.getString(0)?.let { known += it } } }
        var i = 0L; var v = 0L; var a = 0L; var d = 0L; var o = 0L
        val fresh = ArrayList<String>(); val since = System.currentTimeMillis() - 30L * 86_400_000
        val stack = ArrayDeque<java.io.File>(); stack += java.io.File(root)
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast(); val hidden = "/." in dir.path || dir.path.startsWith("$root/Android/")
            // Çöp kutusu ayrıca gösterilir, iki kez sayılmasın.
            for (f in dir.listFiles() ?: continue) {
                if (f.isDirectory) { if (!Trash.isManagedFolder(f.name)) stack += f; continue }
                val s = f.length()
                when (kindOf(f.name)) { Kind.IMAGE -> i += s; Kind.VIDEO -> v += s; Kind.AUDIO -> a += s; Kind.PDF, Kind.DOC, Kind.TEXT -> d += s; else -> if (extOf(f.name) == "lsav") v += s else if (extOf(f.name) == "lsa") i += s else o += s }
                if (!hidden && fresh.size < 2000 && !f.name.startsWith(".") && !hiddenByXiaomi(f.name) && f.path !in known && f.lastModified() > since) fresh += f.path
            }
        }
        return Usage(i, v, a, d, o) to fresh
    }

    /** Yalnız dahili hafızadaki dosyaları toplar. */
    fun usage(root: String): Usage {
        var i = 0L; var v = 0L; var a = 0L; var d = 0L; var o = 0L
        runCatching {
            c.contentResolver.query(uri, arrayOf(F.DATA, F.SIZE), "${F.DATA} LIKE ? AND ${F.SIZE}>0", arrayOf("$root/%"), null)?.use { q ->
                while (q.moveToNext()) {
                    val name = q.getString(0)?.substringAfterLast('/') ?: continue
                    val s = q.getLong(1)
                    when (kindOf(name)) {
                        Kind.IMAGE -> i += s
                        Kind.VIDEO -> v += s
                        Kind.AUDIO -> a += s
                        Kind.PDF, Kind.DOC, Kind.TEXT -> d += s
                        else -> o += s
                    }
                }
            }
        }
        return Usage(i, v, a, d, o)
    }
}
