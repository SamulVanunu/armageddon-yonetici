package com.armageddon.yonetici

import com.armageddon.yonetici.data.*
import com.armageddon.yonetici.ui.paneDirectory
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class FileToolsTest {
    @get:Rule val temp = TemporaryFolder()
    private fun f(name: String, data: String = name): File = File(temp.root, name).apply { parentFile!!.mkdirs(); writeText(data) }

    @Test fun numberingPreviewPreservesExtensionsAndRenamesWithoutDataLoss() {
        val a = f("old.txt", "a")
        val b = f("image.JPG", "b")
        val rows = BatchRename.numbering(listOf(a,b), "new-", 7, 3)
        assertEquals(listOf("new-007.txt", "new-008.JPG"), rows.map { it.destination!!.name })
        assertTrue(rows.all { it.problem == null })
        assertTrue(a.exists()); assertTrue(b.exists())
        val out = BatchRename.apply(rows, Progress())
        assertFalse(out.failed)
        assertEquals(2, out.moved.size)
        assertFalse(a.exists()); assertFalse(b.exists())
        assertEquals("a", File(temp.root,"new-007.txt").readText())
        assertEquals("b", File(temp.root,"new-008.JPG").readText())
    }

    @Test fun replacementAndConflictCannotOverwrite() {
        val a = f("old-1.txt", "source")
        val b = f("old-2.txt", "second")
        val target = f("new-1.txt", "keep")
        val rows = BatchRename.replacement(listOf(a,b), "old", "new")
        assertEquals(RenameProblem.CONFLICT, rows[0].problem)
        assertThrows(IllegalArgumentException::class.java) { BatchRename.apply(rows, Progress()) }
        assertEquals("keep", target.readText()); assertEquals("source", a.readText())
    }

    @Test fun destinationCollisionAfterPreviewStopsAllBeforeWriting() {
        val a = f("a.txt", "source")
        val b = f("b.txt")
        val rows = BatchRename.numbering(listOf(a,b), "x", 1, 1)
        val occupied = f("x2.txt", "existing")
        val outcome = BatchRename.apply(rows, Progress())
        assertTrue(outcome.failed); assertTrue(outcome.moved.isEmpty())
        assertTrue(a.exists()); assertTrue(b.exists()); assertEquals("existing", occupied.readText())
    }

    @Test fun mixedFoldersAndTraversalAreRejected() {
        val a = f("d/a.txt"); val b = f("b.txt")
        assertEquals(RenameProblem.MIXED_FOLDER, BatchRename.numbering(listOf(a,b), "x", 1, 1)[1].problem)
        assertEquals(RenameProblem.INVALID, BatchRename.numbering(listOf(a), "../evil", 1, 1).single().problem)
    }

    @Test fun changedSourceAndPrecancelStopBeforeMutation() {
        val a = f("a", "old"); val rows = BatchRename.numbering(listOf(a), "new", 1, 1)
        a.writeText("changed!")
        assertTrue(BatchRename.apply(rows, Progress()).failed)
        assertTrue(a.exists())
        val p = Progress().apply { cancelled = true }
        assertTrue(BatchRename.apply(BatchRename.numbering(listOf(a), "new", 1, 1), p).cancelled)
        assertTrue(a.exists())
    }

    @Test fun caseInsensitiveAndSymlinkTargetsAreBlocked() {
        val a = f("a.txt")
        f("NEW1.TXT", "case")
        assertEquals(RenameProblem.CONFLICT, BatchRename.numbering(listOf(a), "new", 1, 1).single().problem)
        val link = File(temp.root, "link")
        Files.createSymbolicLink(link.toPath(), a.toPath())
        assertEquals(RenameProblem.UNAVAILABLE, BatchRename.numbering(listOf(link), "other", 1, 1).single().problem)
        assertThrows(java.io.IOException::class.java) { FileChecksum.sha256(link) }
    }

    @Test fun checksumMatchesPublishedKnownVectorAndRejectsBadExpectedHash() {
        val file = f("hash.txt", "abc")
        val hash = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        assertEquals(hash, FileChecksum.sha256(file))
        assertEquals(hash, FileChecksum.normalise("  " + hash.uppercase() + "  "))
        assertNull(FileChecksum.normalise("z".repeat(64)))
        assertNull(FileChecksum.normalise("a".repeat(63)))
    }

    @Test fun checksumCancellationAndMutationAreNotSilentlyAccepted() {
        val file = f("hash.txt", "abc")
        assertThrows(java.util.concurrent.CancellationException::class.java) { FileChecksum.sha256(file) { throw java.util.concurrent.CancellationException() } }
        var changed = false
        assertThrows(java.io.IOException::class.java) {
            FileChecksum.sha256(file) { if (!changed) { file.writeText("changed text"); changed = true } }
        }
    }

    @Test fun dualPaneRejectsNonStorageAndRestrictedDirectories() {
        val root = File(temp.root, "storage").apply { mkdirs() }
        val child = File(root, "Pictures").apply { mkdirs() }
        val privateDir = File(root, "Android/data/app").apply { mkdirs() }
        val obb = File(root, "Android/obb").apply { mkdirs() }
        val outside = File(temp.root, "outside").apply { mkdirs() }
        val alias = File(root, "alias"); Files.createSymbolicLink(alias.toPath(), outside.toPath())
        assertTrue(paneDirectory(child.path,listOf(root.path)))
        assertFalse(paneDirectory(privateDir.path,listOf(root.path)))
        assertFalse(paneDirectory(obb.path,listOf(root.path)))
        assertFalse(paneDirectory(outside.path,listOf(root.path)))
        assertFalse(paneDirectory(alias.path,listOf(root.path)))
    }
}
