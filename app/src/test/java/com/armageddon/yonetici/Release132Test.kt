package com.armageddon.yonetici

import com.armageddon.yonetici.data.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CancellationException

class Release132Test {
    @get:Rule val tmp = TemporaryFolder()
    private fun file(path: String, text: String) = File(tmp.root, path).apply {
        parentFile!!.mkdirs()
        writeText(text)
    }

    @Test fun versionsIncludeLongVersionCode() {
        assertEquals(Upgrade.NEW, compareVersions(null, 88))
        assertEquals(Upgrade.SAME, compareVersions(88, 88))
        assertEquals(Upgrade.OLDER, compareVersions(89, 88))
        assertEquals(Upgrade.NEWER, compareVersions(88, 1L shl 32))
    }

    @Test fun copyOverSelfIsBlocked() {
        val src = file("foo.txt", "abc")
        val hits = FileOps.inspect(listOf(src), tmp.root)
        assertTrue(hits.single().same)
        assertFalse(hits.single().replaceAllowed)
        assertThrows(FileAlreadyExistsException::class.java) {
            FileOps.transfer(listOf(src), tmp.root, false, hits, mapOf(src to Resolution(Conflict.REPLACE)), Progress())
        }
        val dst = FileOps.transfer(listOf(src), tmp.root, false, hits, mapOf(src to Resolution(Conflict.KEEP_BOTH)), Progress())
        assertEquals("foo (1).txt", dst[src]!!.name)
        assertEquals("abc", src.readText())
    }

    @Test fun distinctChoicesOnMove() {
        val items = listOf("a","b","c","d").map { file("src/$it", "new") }
        val dest = tmp.newFolder("dest")
        items.forEach { file("dest/" + it.name, "old") }
        val choices = items.zip(listOf(Resolution(Conflict.REPLACE), Resolution(Conflict.SKIP),
            Resolution(Conflict.KEEP_BOTH), Resolution(Conflict.KEEP_BOTH, "escape.txt"))).toMap()
        val progress = Progress()
        val result = FileOps.transfer(items, dest, true, FileOps.inspect(items, dest), choices, progress)
        assertEquals(3, result.size)
        assertEquals("new", File(dest, "a").readText())
        assertEquals("old", File(dest, "b").readText())
        assertEquals("old", File(dest, "c").readText())
        assertEquals("new", File(dest, "c (1)").readText())
        assertEquals("new", File(dest, "escape.txt").readText())
        assertEquals(listOf("b"), items.filter { it.exists() }.map { it.name })
        assertEquals(9L, progress.done)
    }

    @Test fun sameNameInBatch() {
        val files = listOf(file("src/one", "one"), file("src2/one", "two"))
        val dest = tmp.newFolder("dest")
        val hits = FileOps.inspect(files, dest)
        assertTrue(hits.single().withinBatch)
        assertFalse(hits.single().replaceAllowed)
        FileOps.transfer(files, dest, false, hits, mapOf(files.last() to Resolution(Conflict.KEEP_BOTH)), Progress())
        assertEquals("one", File(dest, "one").readText())
        assertEquals("two", File(dest, "one (1)").readText())
    }

    @Test fun changedSinceInspection() {
        val src = file("src/x", "new")
        val target = file("dest/x", "old")
        val hits = FileOps.inspect(listOf(src), target.parentFile!!)
        target.writeText("changed")
        assertThrows(FileAlreadyExistsException::class.java) {
            FileOps.transfer(listOf(src), target.parentFile!!, true, hits, mapOf(src to Resolution(Conflict.REPLACE)), Progress())
        }
        assertEquals("changed", target.readText())
        assertTrue(src.exists())
    }

    @Test fun changedWhileCopying() {
        val src = file("src/x", "new")
        val target = file("dest/x", "old")
        assertThrows(FileAlreadyExistsException::class.java) {
            FileOps.copyFile(src, target, Progress { if (it.done > 0) target.writeText("changed") })
        }
        assertEquals("changed", target.readText())
        assertEquals(listOf("x"), target.parentFile!!.list()!!.toList())
    }

    @Test fun cancelledDuringPause() {
        val p = Progress()
        p.togglePause()
        assertTrue(p.paused)
        p.cancelled = true
        assertThrows(CancellationException::class.java) { p.check() }
    }

    @Test fun cannotReplaceFolderWithFileOrEscape() {
        val src = file("src/x", "new")
        val target = file("dest/x/data", "old")
        val dest = File(tmp.root, "dest")
        val hits = FileOps.inspect(listOf(src), dest)
        assertFalse(hits.single().replaceAllowed)
        assertThrows(IllegalArgumentException::class.java) {
            FileOps.transfer(listOf(src), dest, true, hits, mapOf(src to Resolution(Conflict.KEEP_BOTH, "../oops")), Progress())
        }
        assertEquals("old", target.readText())
        assertTrue(src.exists())
    }
}
