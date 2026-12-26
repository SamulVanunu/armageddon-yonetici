package com.armageddon.yonetici.data

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.CancellationException

enum class Conflict { SKIP, REPLACE, KEEP_BOTH }

class Progress(val onChange: (Progress) -> Unit = {}) {
    @Volatile var total = 0L
    @Volatile var done = 0L
    @Volatile var current = ""
    @Volatile var cancelled = false
    val touched = ArrayList<String>()
    private var last = 0L

    fun check() { if (cancelled || Thread.currentThread().isInterrupted) throw CancellationException() }
    fun add(n: Long) {
        done += n
        val now = System.nanoTime()
        if (now - last > 80_000_000) { last = now; onChange(this) }
    }
    fun file(name: String) { current = name; onChange(this) }
}

class NoSpaceException : IOException("no space")
class IntoItselfException : IOException("into itself")

object FileOps {
    fun sizeOf(f: File): Long =
        if (f.isDirectory && !isLink(f)) (f.listFiles()?.sumOf { sizeOf(it) } ?: 0L) else f.length()

    private fun isLink(f: File) = java.nio.file.Files.isSymbolicLink(f.toPath())

    /** Klasör içinde boş bir ad bulur: "rapor.pdf" doluysa "rapor (1).pdf". */
    fun freeName(dir: File, name: String, isDir: Boolean = false): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val dot = if (isDir) -1 else name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (f.exists()) f = File(dir, "$base (${i++})$ext")
        return f
    }

    fun conflicts(sources: List<File>, dest: File): List<File> =
        sources.filter { it.parentFile?.canonicalPath != dest.canonicalPath && File(dest, it.name).exists() }

    private fun guardInside(src: File, dest: File) {
        val s = src.canonicalPath
        val d = dest.canonicalPath
        if (src.isDirectory && (d == s || d.startsWith("$s/"))) throw IntoItselfException()
    }

    fun ensureSpace(dest: File, bytes: Long) {
        if (dest.usableSpace in 1 until bytes + 1_000_000) throw NoSpaceException()
    }

    fun copy(sources: List<File>, dest: File, conflict: Conflict, p: Progress) {
        sources.forEach { guardInside(it, dest) }
        p.total = sources.sumOf { sizeOf(it) }
        ensureSpace(dest, p.total)
        for (s in sources) {
            // Aynı klasöre kopyalama her zaman yeni bir kopya oluşturur.
            val same = s.parentFile?.canonicalPath == dest.canonicalPath
            copyInto(s, dest, if (same) Conflict.KEEP_BOTH else conflict, p)
        }
    }

    fun move(sources: List<File>, dest: File, conflict: Conflict, p: Progress) {
        sources.forEach { guardInside(it, dest) }
        val list = sources.filter { it.parentFile?.canonicalPath != dest.canonicalPath }
        p.total = list.sumOf { sizeOf(it) }
        for (s in list) {
            p.check()
            val target = File(dest, s.name)
            p.file(s.name)
            if (!target.exists() || conflict == Conflict.KEEP_BOTH) {
                val t = if (target.exists()) freeName(dest, s.name, s.isDirectory) else target
                val size = sizeOf(s)
                val old = tree(s)
                if (Disk.rename(s, t)) {
                    p.touched += old; p.touched += tree(t); p.add(size)
                    continue
                }
                ensureSpace(dest, size)
            }
            if (copyInto(s, dest, conflict, p)) deleteTree(s, p)
        }
    }

    private fun tree(f: File): List<String> =
        if (f.isDirectory) f.walkTopDown().take(20_000).map { it.path }.toList() else listOf(f.path)

    /** Her şey kopyalandıysa true döner. Atlanan dosya varsa kaynak silinmemelidir. */
    private fun copyInto(src: File, destDir: File, conflict: Conflict, p: Progress): Boolean {
        p.check()
        var target = File(destDir, src.name)
        if (src.isDirectory) {
            if (target.exists() && (conflict == Conflict.KEEP_BOTH || !target.isDirectory)) {
                if (conflict == Conflict.SKIP) { p.add(sizeOf(src)); return false }
                target = freeName(destDir, src.name, true)
            }
            // Listeyi önce al: hedef kaynağın yanındaysa yeni kopya listeye karışmasın.
            val children = src.listFiles() ?: throw IOException(src.path)
            if (!Disk.mkdirs(target)) throw IOException(target.path)
            var all = true
            for (c in children) if (!copyInto(c, target, conflict, p)) all = false
            target.setLastModified(src.lastModified())
            p.touched += target.path
            return all
        }
        if (target.exists()) when (conflict) {
            Conflict.SKIP -> { p.add(src.length()); return false }
            Conflict.KEEP_BOTH -> target = freeName(destDir, src.name)
            Conflict.REPLACE -> if (target.isDirectory) target = freeName(destDir, src.name)
        }
        copyFile(src, target, p)
        return true
    }

    /** Önce geçici dosyaya yazar. Yarıda kalırsa hedefteki eski dosya bozulmaz. */
    fun copyFile(src: File, target: File, p: Progress) {
        p.file(src.name)
        val tmp = File(target.parentFile, ".${System.nanoTime()}.part")
        try {
            FileInputStream(src).use { i ->
                Disk.output(tmp).use { o ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        p.check()
                        val n = i.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        p.add(n.toLong())
                    }
                    Disk.sync(o)
                }
            }
            if (tmp.length() != src.length()) throw IOException("size mismatch: ${src.name}")
            if (Disk.bridge?.handles(target) == true && target.exists()) Disk.delete(target)
            if (!Disk.rename(tmp, target)) {
                if (!(target.exists() && Disk.delete(target) && Disk.rename(tmp, target))) throw IOException(target.path)
            }
            target.setLastModified(src.lastModified())
            p.touched += target.path
        } finally {
            if (tmp.exists()) Disk.delete(tmp)
        }
    }

    fun deleteTree(f: File, p: Progress) {
        p.check()
        if (f.isDirectory && !isLink(f)) f.listFiles()?.forEach { deleteTree(it, p) }
        val path = f.path
        if (!Disk.delete(f) && f.exists()) throw IOException(path)
        p.touched += path
    }

    fun rename(f: File, newName: String): File {
        val t = File(f.parentFile, newName)
        if (t.path == f.path) return f
        // Yalnız harf büyüklüğü değişiyorsa Android'in depolaması aynı dosyayı "var" gösterir.
        val caseOnly = t.name.equals(f.name, ignoreCase = true)
        if (t.exists() && !caseOnly) throw FileAlreadyExistsException(t)
        if (caseOnly && t.exists()) {
            val mid = File(f.parentFile, ".${System.nanoTime()}.ren")
            if (!Disk.rename(f, mid)) throw IOException(f.path)
            if (!Disk.rename(mid, t)) { Disk.rename(mid, f); throw IOException(f.path) }
        } else if (!Disk.rename(f, t)) throw IOException(f.path)
        return t
    }
}
