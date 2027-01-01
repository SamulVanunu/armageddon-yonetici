package com.armageddon.yonetici.data

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.CancellationException

enum class Conflict { SKIP, REPLACE, KEEP_BOTH }

data class Resolution(val action: Conflict, val newName: String? = null)
data class EntryInfo(val directory: Boolean, val bytes: Long, val modified: Long) {
    constructor(f: File) : this(f.isDirectory, f.length(), f.lastModified())
}
data class Collision(
    val source: File, val incoming: EntryInfo, val existing: EntryInfo,
    val replaceAllowed: Boolean, val same: Boolean, val withinBatch: Boolean,
)

class Progress(val onChange: (Progress) -> Unit = {}) {
    @Volatile var total = 0L
    @Volatile var done = 0L
    @Volatile var current = ""
    @Volatile var cancelled = false
    val touched = ArrayList<String>()
    private var last = 0L
    private val started = System.nanoTime()
    private var pauseAt = 0L
    private var pausedTime = 0L
    @Volatile var paused = false
        private set

    @Synchronized fun togglePause() {
        if (paused) pausedTime += System.nanoTime() - pauseAt else pauseAt = System.nanoTime()
        paused = !paused
        onChange(this)
    }

    @Synchronized fun bytesPerSecond(): Long {
        val elapsed = (if (paused) pauseAt else System.nanoTime()) - started - pausedTime
        return if (elapsed < 500_000_000L) 0L else (done.toDouble() * 1e9 / elapsed).toLong()
    }

    fun check() {
        while (paused && !cancelled) {
            try { Thread.sleep(80) } catch (_: InterruptedException) { throw CancellationException() }
        }
        if (cancelled || Thread.currentThread().isInterrupted) throw CancellationException()
    }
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
        inspect(sources, dest).map { it.source }

    fun inspect(sources: List<File>, dest: File): List<Collision> {
        val reserved = mutableMapOf<String, File>()
        return sources.mapNotNull { src ->
            val target = File(dest, src.name)
            val previous = reserved.put(src.name, src)
            val exists = target.exists()
            val other = if (exists) target else previous ?: return@mapNotNull null
            val same = src.canonicalFile == other.canonicalFile
            val allowed = exists && previous == null && !same && !isLink(other) &&
                src.isDirectory == other.isDirectory && !src.canonicalFile.startsWith(other.canonicalFile)
            Collision(src, EntryInfo(src), EntryInfo(other), allowed, same, previous != null)
        }
    }

    /** Resolve the entire selection before writing. Never replace a new, unreviewed target. */
    fun transfer(sources: List<File>, dest: File, move: Boolean, collisions: List<Collision>,
                 choices: Map<File, Resolution>, p: Progress): Map<File, File> {
        val conflicts = collisions.associateBy { it.source }
        val todo = sources.filter { src ->
            if (src in conflicts) require(src in choices)
            choices[src]?.action != Conflict.SKIP && !(move && src.parentFile?.canonicalFile == dest.canonicalFile)
        }
        todo.forEach { guardInside(it, dest) }
        val sizes = todo.associateWith { p.check(); sizeOf(it) }
        p.total = sizes.values.sum()
        if (!move && todo.isNotEmpty()) ensureSpace(dest, p.total)
        val completed = linkedMapOf<File, File>()
        for (src in todo) {
            p.check()
            val choice = choices[src] ?: Resolution(Conflict.KEEP_BOTH)
            val name = choice.newName
            if (name != null) require(isValidName(name) && choice.action == Conflict.KEEP_BOTH)
            val target = when {
                name != null -> File(dest, name).also { if (it.exists()) throw FileAlreadyExistsException(it) }
                choice.action == Conflict.REPLACE -> File(dest, src.name).also {
                    val reviewed = conflicts.getValue(src)
                    if (!reviewed.replaceAllowed || isLink(it) || !it.exists() ||
                        EntryInfo(it) != reviewed.existing || it.canonicalFile == src.canonicalFile)
                        throw FileAlreadyExistsException(it)
                }
                else -> freeName(dest, src.name, src.isDirectory)
            }
            guardInside(src, target)
            if (isLink(src) || isLink(target)) throw IOException(src.path)
            val bytes = sizes.getValue(src)
            if (move) {
                p.file(src.name)
                if (!target.exists() && Disk.bridge?.handles(target) != true) {
                    val old = tree(src)
                    if (Disk.rename(src, target)) {
                        p.touched += old
                        p.touched += tree(target)
                        p.add(bytes)
                        completed[src] = target
                        continue
                    }
                }
                ensureSpace(dest, bytes)
            }
            if (copyInto(src, dest, choice.action, p, target.name)) {
                if (move) deleteTree(src, p)
                completed[src] = target
            }
        }
        return completed
    }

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
    private fun copyInto(src: File, destDir: File, conflict: Conflict, p: Progress, name: String = src.name): Boolean {
        p.check()
        var target = File(destDir, name)
        if (isLink(src) || isLink(target)) throw IOException(src.path)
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
    fun copyFile(src: File, target: File, p: Progress, displayName: String = src.name) {
        val original = if (target.exists()) EntryInfo(target) else null
        p.file(displayName)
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
            p.check()
            if (isLink(target) || (if (target.exists()) EntryInfo(target) else null) != original)
                throw FileAlreadyExistsException(target)
            if (Disk.bridge?.handles(target) == true && target.exists()) {
                // SAF cannot atomically replace. Save the previous file until the rename succeeds.
                val old = File(target.parentFile, ".${System.nanoTime()}.old")
                if (!Disk.rename(target, old)) throw IOException(target.path)
                try {
                    if (!Disk.rename(tmp, target)) throw IOException(target.path)
                } finally {
                    if (!target.exists()) Disk.rename(old, target)
                }
                Disk.delete(old)
            } else if (!Disk.rename(tmp, target)) throw IOException(target.path)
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
