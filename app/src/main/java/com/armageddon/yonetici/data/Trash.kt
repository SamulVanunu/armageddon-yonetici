package com.armageddon.yonetici.data

import org.json.JSONObject
import java.io.File
import java.io.IOException

data class TrashEntry(val dir: File, val content: File, val originalPath: String, val deletedAt: Long, val size: Long)

/** Çöp kutusu silinen dosyayı aynı diskte gizli klasöre taşır, bu yüzden silme ve geri alma anında olur. */
object Trash {
    val DIR = if (com.armageddon.yonetici.BuildConfig.TEST_CHANNEL) ".armageddon_test_trash" else ".armageddon_trash"

    fun isManagedFolder(name: String): Boolean = name == DIR || (name.startsWith(".armageddon_") && name.endsWith("_trash"))

    private fun rootFor(f: File, roots: List<String>): File {
        val r = roots.filter { f.path == it || f.path.startsWith("$it/") }.maxByOrNull { it.length } ?: throw IOException(f.path)
        return File(r, DIR)
    }

    fun put(files: List<File>, roots: List<String>, p: Progress): List<TrashEntry> {
        val out = ArrayList<TrashEntry>()
        p.total = files.size.toLong()
        for ((i, f) in files.withIndex()) {
            p.check(); p.file(f.name)
            val root = rootFor(f, roots)
            if (!Disk.mkdirs(root)) throw IOException(root.path)
            File(root, ".nomedia").let { if (!it.exists()) Disk.output(it).close() }
            val dir = File(root, "${System.currentTimeMillis()}_$i")
            val holder = File(dir, "f")
            if (!Disk.mkdirs(holder)) throw IOException(dir.path)
            val now = System.currentTimeMillis()
            val size = FileOps.sizeOf(f)
            val paths = if (f.isDirectory) f.walkTopDown().take(20_000).map { it.path }.toList() else listOf(f.path)
            Disk.output(File(dir, "info.json")).use { it.write(JSONObject().put("path", f.path).put("time", now).put("size", size).toString().toByteArray()) }
            val target = File(holder, f.name)
            if (!Disk.rename(f, target)) { Disk.deleteAll(dir); throw IOException(f.path) }
            p.touched += paths
            p.add(1)
            out += TrashEntry(dir, target, f.path, now, size)
        }
        return out
    }

    fun list(roots: List<String>): List<TrashEntry> = roots.flatMap { r ->
        File(r, DIR).listFiles()?.filter { it.isDirectory }?.mapNotNull { d ->
            val c = File(d, "f").listFiles()?.firstOrNull() ?: return@mapNotNull null
            // Guard parsing *and* reading fields as one operation. Malformed/unsupported metadata
            // must never turn an otherwise readable payload into an unavailable trash listing.
            runCatching {
                val j = JSONObject(File(d, "info.json").readText())
                TrashEntry(d, c, j.optString("path").orEmpty().ifEmpty { File(r, c.name).path },
                    j.optLong("time"), j.optLong("size"))
            }.getOrElse { TrashEntry(d, c, File(r, c.name).path, d.lastModified(), c.length()) }
        }.orEmpty()
    }.sortedByDescending { it.deletedAt }

    fun restore(entries: List<TrashEntry>, p: Progress): List<File> = entries.map { e ->
        p.check()
        val want = File(e.originalPath)
        val parent = want.parentFile ?: throw IOException(e.originalPath)
        if (!Disk.mkdirs(parent)) throw IOException(parent.path)
        val t = FileOps.freeName(parent, want.name, e.content.isDirectory)
        if (!Disk.rename(e.content, t)) throw IOException(t.path)
        Disk.deleteAll(e.dir)
        p.touched += if (t.isDirectory) t.walkTopDown().take(20_000).map { it.path }.toList() else listOf(t.path)
        t
    }

    fun purge(entries: List<TrashEntry>, p: Progress) {
        p.total = entries.size.toLong()
        entries.forEach { p.check(); p.file(it.content.name); if (!Disk.deleteAll(it.dir)) throw IOException(it.dir.path); p.add(1) }
    }

    fun purgeOld(roots: List<String>, days: Int, now: Long = System.currentTimeMillis()): Int {
        if (days <= 0) return 0
        val old = list(roots).filter { now - it.deletedAt > days * 86_400_000L }
        old.forEach { runCatching { Disk.deleteAll(it.dir) } }
        return old.size
    }
}
