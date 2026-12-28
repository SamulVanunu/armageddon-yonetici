package com.armageddon.yonetici.cleanup

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EmptyFolderCleanerTest {
    @get:Rule val temp = TemporaryFolder()
    private val root get() = temp.root.canonicalFile
    private fun folder(path: String) = File(root, path).also { check(it.mkdirs()) }
    private fun remove(dir: File) = ProcessBuilder("rmdir", dir.absolutePath).start().waitFor() == 0

    @Test fun nested() {
        val leaf = folder("a/b")
        val cleaner = EmptyFolderCleaner(root)
        val found = cleaner.scan()
        assertEquals(listOf(leaf, leaf.parentFile), found)
        assertEquals(found, cleaner.removeSelected(found.toSet(), removeEmptyDirectory = ::remove).removed)
        assertTrue(root.exists())
    }

    @Test fun parentOnly() {
        val leaf = folder("a/b")
        val result = EmptyFolderCleaner(root).removeSelected(setOf(leaf.parentFile)) { error("unexpected") }
        assertEquals(listOf(leaf.parentFile), result.skipped)
        assertTrue(leaf.exists())
    }

    @Test fun protectedPaths() {
        listOf("Android/data/foo", "sYsTeM/test", ".hidden/x", "Trash/old", "DCIM", "Download",
            "outer/excluded", "hasFile").forEach { folder(it) }
        File(root, "hasFile/.nomedia").writeText("")
        val child = folder("Download/empty")
        assertEquals(listOf(child), EmptyFolderCleaner(root, setOf(File(root,"outer/excluded"))).scan())
    }

    @Test fun unreadable() {
        val unavailable = folder("parent/unknown")
        assertTrue(EmptyFolderCleaner(root) { if (it == unavailable) null else it.listFiles() }.scan().isEmpty())
    }

    @Test fun linksAreSkipped() {
        val target = folder("target")
        val parent = folder("parent")
        val link = File(parent, "alias").toPath()
        Files.createSymbolicLink(link, target.toPath())
        try { assertEquals(listOf(target), EmptyFolderCleaner(root).scan()) }
        finally { Files.delete(link) }
    }

    @Test fun lateWrite() {
        val dir = folder("late")
        val cleaner = EmptyFolderCleaner(root)
        val selected = cleaner.scan().toSet()
        File(dir, "new").writeText("keep")
        assertTrue(cleaner.removeSelected(selected) { error("unexpected") }.removed.isEmpty())
        assertEquals("keep", File(dir, "new").readText())
    }

    @Test fun raceAtRemoval() {
        val dir = folder("race")
        val result = EmptyFolderCleaner(root).removeSelected(setOf(dir)) {
            File(it, "new").writeText("keep")
            remove(it)
        }
        assertEquals(listOf(dir), result.skipped)
        assertTrue(File(dir, "new").exists())
    }

    @Test fun cancelledAndOutside() {
        val dir = folder("one")
        val cleaner = EmptyFolderCleaner(root)
        assertTrue(cleaner.removeSelected(setOf(dir), { true }) { error("unexpected") }.cancelled)
        val outside = setOf(root, root.parentFile)
        assertEquals(outside, cleaner.removeSelected(outside) { error("unexpected") }.skipped.toSet())
    }
}
