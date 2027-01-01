package com.armageddon.yonetici.data

import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

object Finder {
    /** Tüm klasörleri gezer. onHit çağrılırken false dönerse durur. */
    fun search(roots: List<File>, query: String, hidden: Boolean, active: () -> Boolean, onHit: (FileItem) -> Boolean) {
        val q = foldText(query.trim())
        if (q.isEmpty()) return
        val stack = ArrayDeque(roots)
        while (stack.isNotEmpty()) {
            if (!active()) return
            val dir = stack.removeFirst()
            val kids = dir.listFiles() ?: continue
            for (f in kids) {
                if (Trash.isManagedFolder(f.name) || (!hidden && f.name.startsWith("."))) continue
                if (foldText(f.name).contains(q) && !onHit(FileItem.from(f))) return
                if (f.isDirectory) stack.addLast(f)
            }
        }
    }

    /** Önce boyut, sonra ilk 64 KB, en son tam içerik karşılaştırılır. Yalnız birebir aynı dosyalar eşleşir. */
    fun duplicates(files: List<FileItem>, active: () -> Boolean, progress: (Float) -> Unit = {}): List<List<FileItem>> {
        val candidates = files.filter { it.size > 0 }.groupBy { it.size }.values.filter { it.size > 1 }
        val total = candidates.sumOf { it.size }.coerceAtLeast(1)
        var done = 0
        val out = ArrayList<List<FileItem>>()
        for (g in candidates) {
            if (!active()) return out
            val heads = g.groupBy { hash(it.file, 65_536) }
            for ((h, same) in heads) if (h != null && same.size > 1) {
                same.groupBy { if (!active()) null else hash(it.file, Long.MAX_VALUE) }.forEach { (k, v) ->
                    if (k != null && v.size > 1) out += v.sortedBy { it.modified }
                }
            }
            done += g.size
            progress(done.toFloat() / total)
        }
        return out.sortedByDescending { it[0].size * (it.size - 1) }
    }

    private fun hash(f: File, limit: Long): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(f, "r").use { r ->
            val b = ByteArray(1 shl 16)
            var left = limit
            while (left > 0) {
                val n = r.read(b, 0, minOf(left, b.size.toLong()).toInt())
                if (n < 0) break
                md.update(b, 0, n); left -= n
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()
}
