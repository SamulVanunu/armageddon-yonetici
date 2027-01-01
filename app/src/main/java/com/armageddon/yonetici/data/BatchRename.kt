package com.armageddon.yonetici.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale
import java.util.concurrent.CancellationException

enum class RenameProblem { UNAVAILABLE, INVALID, CONFLICT, MIXED_FOLDER }
data class RenamePreview(val source: File, val destination: File?, val problem: RenameProblem?, internal val identity: FileIdentity?)
data class FileIdentity(val size: Long, val modified: Long, val directory: Boolean, val key: String?) {
    companion object {
        fun read(f: File): FileIdentity {
            val a = Files.readAttributes(f.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            if (a.isSymbolicLink || (!a.isRegularFile && !a.isDirectory)) throw IOException("unsupported source")
            return FileIdentity(a.size(), a.lastModifiedTime().toMillis(), a.isDirectory, a.fileKey()?.toString())
        }
    }
}
data class BatchRenameResult(val moved: Map<File, File>, val failed: Boolean, val cancelled: Boolean = false)

object BatchRename {
    private fun stem(f: File): Pair<String, String> {
        val n = f.name
        val dot = if (f.isDirectory) -1 else n.lastIndexOf('.')
        return if (dot > 0) n.substring(0, dot) to n.substring(dot) else n to ""
    }

    fun numbering(files: List<File>, prefix: String, first: Int, digits: Int): List<RenamePreview> =
        preview(files) { f, i ->
            val (_, suffix) = stem(f)
            require(first >= 0 && first <= 999999999 && digits in 1..9)
            prefix + (first.toLong() + i).toString().padStart(digits, '0') + suffix
        }
    fun replacement(files: List<File>, find: String, replace: String): List<RenamePreview> =
        preview(files) { f, _ ->
            require(find.isNotEmpty())
            val (base, suffix) = stem(f)
            base.replace(find, replace) + suffix
        }

    private fun preview(files: List<File>, name: (File, Int) -> String): List<RenamePreview> {
        // Case folding is intentionally conservative: it also prevents conflicts on FAT/exFAT.
        val unique = files.distinctBy { it.absolutePath }
        val parent = unique.firstOrNull()?.parentFile?.let { runCatching { it.canonicalFile }.getOrNull() }
        val rows = unique.mapIndexed { i, f ->
            val id = runCatching { FileIdentity.read(f) }.getOrNull()
            if (id == null) return@mapIndexed RenamePreview(f, null, RenameProblem.UNAVAILABLE, null)
            val p = f.parentFile?.let { runCatching { it.canonicalFile }.getOrNull() }
            if (p == null || parent == null || p != parent)
                return@mapIndexed RenamePreview(f, null, RenameProblem.MIXED_FOLDER, id)
            val n = runCatching { name(f, i) }.getOrNull()
            if (n == null || !isValidName(n) || n != n.trim() || n.endsWith('.'))
                return@mapIndexed RenamePreview(f, null, RenameProblem.INVALID, id)
            RenamePreview(f, File(f.parentFile, n), null, id)
        }
        // An occupied destination is never overwritten, including one of the selected sources.
        val names = parent?.list()?.map { it.lowercase(Locale.ROOT) }?.toSet()
        val duplicates = rows.mapNotNull { it.destination?.name?.lowercase(Locale.ROOT) }.groupingBy { it }.eachCount()
        return rows.map { row ->
            val target = row.destination
            if (row.problem != null || target == null) row
            else when {
                names == null -> row.copy(problem = RenameProblem.UNAVAILABLE)
                (duplicates[target.name.lowercase(Locale.ROOT)] ?: 0) > 1 -> row.copy(problem = RenameProblem.CONFLICT)
                target.name != row.source.name && target.name.lowercase(Locale.ROOT) in names -> row.copy(problem = RenameProblem.CONFLICT)
                else -> row
            }
        }
    }

    /** Revalidate the reviewed plan before writing, and never ask the platform to replace a destination. */
    fun apply(rows: List<RenamePreview>, p: Progress): BatchRenameResult {
        require(rows.isNotEmpty() && rows.all { it.problem == null && it.destination != null && it.identity != null })
        val moving = rows.filter { it.destination!!.name != it.source.name }
        val completed = linkedMapOf<File, File>()
        fun validate(row: RenamePreview) {
            if (FileIdentity.read(row.source) != row.identity) throw IOException("source changed")
            val target = row.destination!!
            val dir = row.source.parentFile ?: throw IOException("no parent")
            if (!isValidName(target.name) || target.parentFile?.canonicalFile != dir.canonicalFile) throw IOException("invalid destination")
            val names = dir.list() ?: throw IOException("unreadable folder")
            if (names.any { it.equals(target.name, ignoreCase = true) }) throw FileAlreadyExistsException(target)
        }
        try {
            p.total = moving.size.toLong()
            moving.forEach { p.check(); validate(it) }
            for (r in moving) {
                p.check(); validate(r)
                val target = r.destination!!
                p.file(r.source.name)
                // Files.move without REPLACE_EXISTING: destination collisions must fail.
                Files.move(r.source.toPath(), target.toPath())
                completed[r.source] = target
                p.touched += r.source.path
                p.touched += target.path
                p.add(1)
            }
            return BatchRenameResult(completed, false)
        } catch (_: CancellationException) {
            return BatchRenameResult(completed, false, true)
        } catch (_: IOException) {
            return BatchRenameResult(completed, true)
        } catch (_: SecurityException) {
            return BatchRenameResult(completed, true)
        }
    }
}
