package com.armageddon.yonetici

import com.armageddon.yonetici.data.Trash
import com.armageddon.yonetici.data.TrashStats
import com.armageddon.yonetici.data.TrashStatsReader
import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TrashStatsTest {
    @get:Rule val temp = TemporaryFolder()
    private fun holder(root: File, name: String): File = File(root, "${Trash.DIR}/$name/f").apply { mkdirs() }

    @Test fun emptyRequiresReadableRoots() {
        assertEquals(TrashStats.Ready(emptyList(), 0, 0), TrashStatsReader.read(listOf(temp.root.path)))
        assertEquals(TrashStats.Unknown, TrashStatsReader.read(emptyList()))
        assertEquals(TrashStats.Unknown, TrashStatsReader.read(listOf(File(temp.root, "offline").path)))
    }

    @Test fun actualSizesNestedFilesAndEmptyFolderAcrossVolumes() {
        val a = temp.newFolder("a")
        val b = temp.newFolder("b")
        val folder = File(holder(a, "entry1"), "folder").apply { mkdirs() }
        File(folder, "one").writeBytes(ByteArray(17))
        File(folder, "sub").mkdir()
        File(folder, "sub/two").writeBytes(ByteArray(31))
        File(holder(b, "entry2"), "empty").mkdir()
        File(holder(b, "entry3"), "zero").createNewFile()
        val s = TrashStatsReader.read(listOf(a.path, b.path, a.path)) as TrashStats.Ready
        assertEquals(3, s.entries.size)
        assertEquals(3L, s.files)
        assertEquals(48L, s.bytes)
    }

    @Test fun unreadableIncompleteAndBudgetNotReportedEmpty() {
        holder(temp.root, "incomplete")
        assertEquals(TrashStats.Unknown, TrashStatsReader.read(listOf(temp.root.path)))
        File(holder(temp.root, "incomplete"), "one").writeText("x")
        assertEquals(TrashStats.Unknown, TrashStatsReader.read(listOf(temp.root.path), maxNodes = 1))
    }

    @Test fun metadataAndLinksAreNotCountedAsFiles() {
        val h = holder(temp.root, "entry")
        File(h.parentFile, "info.json").writeText("""{"path":"/old/file","size":999999}""")
        File(h, "payload").writeBytes(ByteArray(3))
        assertEquals("payload", Trash.list(listOf(temp.root.path)).single().content.name)
        val s = TrashStatsReader.read(listOf(temp.root.path)) as TrashStats.Ready
        assertEquals(1L, s.files)
        assertEquals(3L, s.bytes)
        // Malformed bounded metadata cannot hide the actual payload.
        File(h.parentFile, "info.json").writeText("{bad-json")
        assertEquals(3L, (TrashStatsReader.read(listOf(temp.root.path)) as TrashStats.Ready).bytes)
        // But an oversized metadata file must still fail closed.
        File(h.parentFile, "info.json").writeBytes(ByteArray(64 * 1024 + 1))
        assertEquals(TrashStats.Unknown, TrashStatsReader.read(listOf(temp.root.path)))
        File(h.parentFile, "info.json").delete()
        val target = temp.newFolder("other")
        File(target, "private").writeText("outside")
        Files.createSymbolicLink(File(h.parentFile!!.parentFile, "link").toPath(), target.toPath())
        assertEquals(TrashStats.Unknown, TrashStatsReader.read(listOf(temp.root.path)))
    }
}
