package com.armageddon.yonetici.cleanup

import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * Run on an IO worker. Supply a trusted local storage root, never a SAF URI.
 * The removal adapter must refuse files, links and nonempty directories
 * atomically (rmdir semantics). Never pass File.delete or recursive delete.
 */
internal class EmptyFolderCleaner(
    root: File,
    excluded: Set<File> = emptySet(),
    private val list: (File) -> Array<File>? = { it.listFiles() }
) {
    private val base = root.canonicalFile
    private val exclusions = excluded.map { it.absoluteFile.normalize() }.toSet()
    private val blocked = setOf("android", "system", "lost.dir", "trash", "recycler",
        "recycled", "recyclebin", "recycle.bin", "\$recycle.bin", "çöp kutusu")
    private val standard = setOf("dcim", "download", "downloads", "documents", "pictures",
        "music", "alarms", "audiobooks", "movies", "notifications", "podcasts",
        "recordings", "ringtones", "screenshots", "bluetooth", "camera", "fonts", "media")

    data class Result(val removed: List<File>, val skipped: List<File>, val cancelled: Boolean)

    private fun contents(dir: File): Array<File>? = try {
        if (!dir.isDirectory || dir.canonicalFile != dir || !dir.canRead()) null
        else list(dir)
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

    private fun allowed(dir: File): Boolean {
        val name = dir.name.lowercase(Locale.ROOT)
        return !name.startsWith(".") && name !in blocked && dir !in exclusions
    }

    // A protected or unreadable child also prevents its parent from qualifying.
    fun scan(cancelled: () -> Boolean = { false }): List<File> {
        val candidates = mutableListOf<File>()
        fun visit(dir: File, depth: Int): Boolean {
            if (depth > 128 || cancelled() || dir in exclusions) return false
            val children = contents(dir) ?: return false
            var empty = true
            for (child in children) {
                if (cancelled()) return false
                if (child.parentFile != dir || !allowed(child) || !visit(child, depth + 1)) {
                    empty = false
                }
            }
            if (!empty || dir == base || dir.name.lowercase(Locale.ROOT) in standard) return false
            candidates.add(dir)
            return true
        }
        if (base.parentFile != null) visit(base, 0)
        return if (cancelled()) emptyList() else candidates
    }

    // Rescan after confirmation. Never add newly discovered paths to the selection.
    fun removeSelected(
        selected: Set<File>,
        cancelled: () -> Boolean = { false },
        removeEmptyDirectory: (File) -> Boolean
    ): Result {
        val pending = selected.toMutableSet()
        val removed = mutableListOf<File>()
        for (dir in scan(cancelled)) {
            if (cancelled()) break
            if (dir !in pending || contents(dir)?.isEmpty() != true) continue
            if (cancelled()) break
            val ok = try {
                removeEmptyDirectory(dir)
            } catch (_: IOException) {
                false
            } catch (_: SecurityException) {
                false
            }
            if (ok) {
                pending.remove(dir)
                removed.add(dir)
            }
        }
        return Result(removed, pending.toList(), cancelled())
    }
}
