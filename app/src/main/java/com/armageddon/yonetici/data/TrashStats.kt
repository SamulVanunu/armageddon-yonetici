package com.armageddon.yonetici.data

import java.io.File
import java.io.IOException
import java.util.ArrayDeque
import kotlin.coroutines.cancellation.CancellationException

/** A complete scan or explicitly unknown. Only a complete zero-entry scan can hide the card. */
sealed interface TrashStats {
    data object Loading : TrashStats
    data object Unknown : TrashStats
    data class Ready(val entries: List<TrashEntry>, val files: Long, val bytes: Long) : TrashStats
}

object TrashStatsReader {
    // Bound metadata traversal; never read payload contents or follow links.
    fun read(
        roots: List<String>,
        maxNodes: Int = 100_000,
        budgetMs: Long = 2_500,
        checkCancelled: () -> Unit = {},
    ): TrashStats {
        if (roots.isEmpty()) return TrashStats.Unknown
        val start = System.nanoTime()
        var nodes = 0
        fun check() {
            checkCancelled()
            if (++nodes > maxNodes || (System.nanoTime() - start) / 1_000_000 >= budgetMs) throw IOException("scan budget")
        }
        fun children(f: File): Array<File> {
            check()
            return f.listFiles() ?: throw IOException("unavailable directory")
        }
        fun checkLink(f: File) {
            if (f.canonicalFile != File(f.parentFile!!.canonicalFile, f.name)) throw IOException("symbolic link")
        }
        return try {
            var files = 0L
            var bytes = 0L
            val entryPaths = mutableSetOf<String>()
            val uniqueRoots = roots.map { File(it).canonicalFile }.distinct()
            for (root in uniqueRoots) {
                // A missing directory only means empty if the whole parent was readable.
                val trash = children(root).firstOrNull { it.name == Trash.DIR } ?: continue
                checkLink(trash)
                for (entry in children(trash)) {
                    checkLink(entry)
                    if (entry.name == ".nomedia" && entry.isFile) continue
                    if (!entry.isDirectory) throw IOException("unknown trash entry")
                    val holder = File(entry, "f")
                    checkLink(holder)
                    val content = children(holder).singleOrNull() ?: throw IOException("incomplete trash entry")
                    val metadata = File(entry, "info.json")
                    checkLink(metadata)
                    if (metadata.exists() && (!metadata.isFile || metadata.length() > 64 * 1024)) throw IOException("invalid trash metadata")
                    entryPaths += entry.canonicalPath
                    val pending = ArrayDeque<File>()
                    pending.add(content)
                    while (pending.isNotEmpty()) {
                        check()
                        val node = pending.removeLast()
                        checkLink(node)
                        if (node.isDirectory) {
                            for (child in children(node)) pending.add(child)
                        } else if (node.isFile && node.canRead()) {
                            files = Math.addExact(files, 1L)
                            bytes = Math.addExact(bytes, node.length())
                        } else throw IOException("unavailable trash content")
                    }
                }
            }
            check()
            val entries = Trash.list(uniqueRoots.map { it.path })
            check()
            if (entries.map { it.dir.canonicalPath }.toSet() != entryPaths || entries.size != entryPaths.size) TrashStats.Unknown
            else TrashStats.Ready(entries, files, bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            TrashStats.Unknown
        }
    }
}
