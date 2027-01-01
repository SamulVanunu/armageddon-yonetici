package com.armageddon.yonetici

import com.armageddon.yonetici.wireless.LocalSync
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class LocalSyncTest {
    private fun stat(mode: Int, size: Long = 0, error: Int = 0) =
        ByteBuffer.allocate(72).order(ByteOrder.LITTLE_ENDIAN)
            .put("LST2".toByteArray()).putInt(error).putLong(0).putLong(0).putInt(mode)
            .putInt(0).putInt(0).putInt(0).putLong(size).putLong(0).putLong(0).putLong(0).array()

    private fun dent(name: String, mode: Int): ByteArray {
        val b = name.toByteArray()
        return ByteBuffer.allocate(76 + b.size).order(ByteOrder.LITTLE_ENDIAN)
            .put("DNT2".toByteArray()).putInt(0).putLong(0).putLong(0).putInt(mode)
            .putInt(0).putInt(0).putInt(0).putLong(0).putLong(0).putLong(0).putLong(0)
            .putInt(b.size).put(b).array()
    }
    private fun header(id: String, size: Int) =
        ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).put(id.toByteArray()).putInt(size).array()
    private fun done() = "DONE".toByteArray() + ByteArray(72)

    @Test fun validatesLocalPairingInputs() {
        assertEquals(38123, LocalSync.port("38123"))
        listOf("5555", "0", "65536", "-1", "x", "22").forEach { assertNull(LocalSync.port(it)) }
        assertTrue(LocalSync.code("012345"))
        assertFalse(LocalSync.code("1234"))
        assertFalse(LocalSync.code("12345x"))
    }

    @Test fun onlyCurrentProfileSharedRoots() {
        assertEquals("/storage/emulated/0/Android/data/com.example", LocalSync.absolute(0, "Android/data/com.example"))
        assertEquals("/storage/emulated/10/Android/obb", LocalSync.absolute(10, "Android/obb"))
        listOf("Android/data/../media", "/data/user/0", "Android/data//app", "Android/data2").forEach {
            assertTrue(runCatching { LocalSync.absolute(0, it) }.isFailure)
        }
    }

    @Test fun parsesDirAndIgnoresSymlink() {
        val input = stat(0x4000) + stat(0x4000) + dent(".", 0x4000) + dent("..", 0x4000) +
            dent("file.txt", 0x8000) + dent("app", 0x4000) + dent("escape", 0xa000) + done()
        val out = ByteArrayOutputStream()
        val rows = LocalSync.list(ByteArrayInputStream(input), out, 0, "Android/data")
        assertEquals(listOf(LocalSync.Entry("app", true), LocalSync.Entry("file.txt", false)), rows)
        assertFalse(out.toString().contains("SEND"))
        assertFalse(out.toString().contains("shell:"))
    }

    @Test fun deniesInaccessibleDirectoryRatherThanShowFalseEmpty() {
        val input = stat(0x4000) + stat(0x4000) + done()
        assertTrue(runCatching { LocalSync.list(ByteArrayInputStream(input), ByteArrayOutputStream(), 0, "Android/data") }.isFailure)
    }

    @Test fun emptyDirectoryCanBeVerified() {
        val input = stat(0x4000) + stat(0x4000) + dent(".", 0x4000) + dent("..", 0x4000) + done()
        assertTrue(LocalSync.list(ByteArrayInputStream(input), ByteArrayOutputStream(), 0, "Android/data").isEmpty())
    }

    @Test fun copiesExactBytesOnlyAfterRegularFileCheck() {
        val bytes = byteArrayOf(0, 1, -1, 5)
        val input = stat(0x4000) + stat(0x4000) + stat(0x8000, 4) + header("DATA", 4) + bytes + header("DONE", 0)
        val output = ByteArrayOutputStream()
        LocalSync.copy(ByteArrayInputStream(input), ByteArrayOutputStream(), 0, "Android/data/file", output, {})
        assertArrayEquals(bytes, output.toByteArray())
    }

    @Test fun rejectsSymlinkAndTruncatedFile() {
        val unsafe = stat(0x4000) + stat(0x4000) + stat(0xa000)
        assertTrue(runCatching { LocalSync.copy(ByteArrayInputStream(unsafe), ByteArrayOutputStream(), 0,
            "Android/data/link", ByteArrayOutputStream(), {}) }.isFailure)
        val partial = stat(0x4000) + stat(0x4000) + stat(0x8000, 3) + header("DATA", 1) + byteArrayOf(1) + header("DONE", 0)
        assertTrue(runCatching { LocalSync.copy(ByteArrayInputStream(partial), ByteArrayOutputStream(), 0,
            "Android/data/file", ByteArrayOutputStream(), {}) }.isFailure)
    }
}
