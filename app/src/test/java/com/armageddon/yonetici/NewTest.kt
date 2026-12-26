package com.armageddon.yonetici

import com.armageddon.yonetici.data.*
import com.armageddon.yonetici.ui.arcChildren
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.net.ServerSocket
import java.nio.charset.Charset
import java.util.concurrent.CancellationException
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class NewTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun f(d: File, n: String, b: ByteArray) = File(d, n).apply { parentFile!!.mkdirs(); writeBytes(b) }
    private val big = ByteArray(700_000) { (it * 7).toByte() }

    private fun lockedZip(m: EncryptionMethod): File {
        val d = tmp.newFolder(); f(d, "Kaş/Işık.bin", big); f(d, "not.txt", "merhaba".toByteArray())
        val z = File(d, "k.zip")
        ZipFile(z, "gizli".toCharArray()).use { x -> val p = ZipParameters().apply { isEncryptFiles = true; encryptionMethod = m }; x.addFolder(File(d, "Kaş"), p); x.addFile(File(d, "not.txt"), p) }
        return z
    }
    @Test fun lockedZips() {
        for (m in listOf(EncryptionMethod.AES, EncryptionMethod.ZIP_STANDARD)) {
            val z = lockedZip(m); val out = tmp.newFolder()
            assertTrue(Archives.list(z).encrypted)
            assertThrows(PasswordNeeded::class.java) { Archives.extract(z, null, out, emptySet(), "", Progress()) }
            assertThrows(WrongPassword::class.java) { Archives.extract(z, "yanlis", out, emptySet(), "", Progress()) }
            assertTrue(out.walk().none { it.isFile })
            assertEquals(2, Archives.extract(z, "gizli", out, emptySet(), "", Progress()))
            assertArrayEquals(big, File(out, "Kaş/Işık.bin").readBytes())
        }
    }
    @Test fun sevenZ() {
        val d = tmp.newFolder(); val a = f(d, "Kaş/Işık.bin", big)
        for (pw in listOf(null, "gizli")) {
            val z = File(d, "a$pw.7z")
            SevenZOutputFile(z, pw?.toCharArray()).use { o -> o.putArchiveEntry(o.createArchiveEntry(a, "Kaş/Işık.bin")); o.write(big); o.closeArchiveEntry() }
            val out = tmp.newFolder()
            if (pw != null) {
                assertThrows(PasswordNeeded::class.java) { Archives.extract(z, null, out, emptySet(), "", Progress()) }
                assertThrows(WrongPassword::class.java) { Archives.extract(z, "yanlis", out, emptySet(), "", Progress()) }
            }
            assertEquals(1, Archives.extract(z, pw, out, emptySet(), "", Progress())); assertArrayEquals(big, File(out, "Kaş/Işık.bin").readBytes())
        }
    }
    @Test fun oldTurkishZipNames() {
        val d = tmp.newFolder(); val z = File(d, "eski.zip")
        java.util.zip.ZipOutputStream(z.outputStream(), Charset.forName("IBM857")).use { it.putNextEntry(java.util.zip.ZipEntry("Şubat Işığı.txt")); it.write(1); it.closeEntry() }
        assertEquals("Şubat Işığı.txt", Archives.list(z).entries.single().path)
    }
    @Test fun extractPartNeverOverwrites() {
        val d = tmp.newFolder(); val z = File(d, "k.zip")
        java.util.zip.ZipOutputStream(z.outputStream()).use { o -> for (n in listOf("T/K/1.txt", "T/K/2.txt", "T/x.txt", "T/y.txt")) { o.putNextEntry(java.util.zip.ZipEntry(n)); o.write(n.toByteArray()); o.closeEntry() } }
        val out = tmp.newFolder(); f(out, "x.txt", "eski".toByteArray()); f(out, "K/1.txt", "eski".toByteArray())
        assertEquals(3, Archives.extract(z, null, out, setOf("T/K", "T/x.txt"), "T", Progress()))
        assertEquals("eski", File(out, "x.txt").readText()); assertEquals("T/x.txt", File(out, "x (1).txt").readText()); assertEquals("eski", File(out, "K/1.txt").readText())
        assertEquals("T/K/2.txt", File(out, "K (1)/2.txt").readText()); assertFalse(File(out, "y.txt").exists())
        val c = arcChildren(Archives.list(z).entries, "T"); assertEquals(listOf("K", "x.txt", "y.txt"), c.map { it.name }); assertEquals(2, c[0].count)
    }
    @Test fun oldPhoneKeyMatches() { val s = VaultCrypto.random(16); assertArrayEquals(VaultCrypto.derive("482916".toCharArray(), s, 5000), VaultCrypto.deriveOld("482916".toCharArray(), s, 5000)) }

    /** TV ve telefon gerçek soketle konuşur. */
    private fun pair(tvCode: String, phoneCode: String, dest: File, items: List<File>, p: Progress = Progress()): Pair<Throwable?, Throwable?> {
        ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress()).use { s ->
            var tv: Throwable? = null
            val t = thread { tv = runCatching { s.accept().use { c -> c.soTimeout = 20_000; Transfer.receive(Channel.open(c.getInputStream(), c.getOutputStream(), tvCode, true), dest, Progress()) { _, _, _, _, _ -> } } }.exceptionOrNull() }
            val phone = runCatching { Transfer.send("127.0.0.1", s.localPort, phoneCode, items, p) }.exceptionOrNull()
            t.join(30_000); return tv to phone
        }
    }
    @Test fun sendToTv() {
        val a = tmp.newFolder(); val b = tmp.newFolder(); val v = f(a, "Köy evi.mp4", ByteArray(3_000_001) { (it % 251).toByte() }); f(a, "Klasör/alt/ş.txt", "1".toByteArray()); f(a, "Klasör/boş.txt", ByteArray(0)); f(b, "Köy evi.mp4", "eski".toByteArray())
        val r = pair("482916", "482916", b, listOf(v, File(a, "Klasör")))
        assertNull(r.first); assertNull(r.second)
        assertEquals("eski", File(b, "Köy evi.mp4").readText()); assertArrayEquals(v.readBytes(), File(b, "Köy evi (1).mp4").readBytes()); assertEquals("1", File(b, "Klasör/alt/ş.txt").readText()); assertEquals(0, File(b, "Klasör/boş.txt").length())
        assertTrue(b.walk().none { it.name.endsWith(".part") })
    }
    @Test fun wrongCodeSendsNothing() {
        val a = tmp.newFolder(); val b = tmp.newFolder(); val r = pair("482916", "482917", b, listOf(f(a, "x", big)))
        assertTrue(r.first is WrongCode); assertTrue("${r.second}", r.second is WrongCode); assertEquals(0, b.list()!!.size)
    }
    @Test fun cancelledSendLeavesNoHalfFile() {
        val a = tmp.newFolder(); val b = tmp.newFolder(); val r = pair("1", "1", b, listOf(f(a, "x", ByteArray(8_000_000))), Progress { it.cancelled = it.done > 0 })
        assertTrue(r.second is CancellationException); assertNotNull(r.first); assertEquals(0, b.list()!!.size)
    }
    @Test fun watchRules() {
        val w = Watch(RuntimeEnvironment.getApplication()); val v = f(tmp.newFolder(), "a.mp4", ByteArray(1)); val h = 3_600_000L
        w.save(v.path, h / 2, h, 1); assertEquals(h / 2, w.get(v.path)!!.position); assertEquals(1, w.recent(5).size)
        w.save(v.path, h - 1000, h, 2); assertNull(w.get(v.path)); w.save(v.path, 5000, h, 3); assertNull(w.get(v.path)); w.save(v.path, 20_000, 40_000, 3); assertNull(w.get(v.path))
        w.save("/yok.mp4", h / 2, h, 4); assertEquals(0, w.recent(5).size)
    }
    @Test fun subtitleNames() {
        val d = tmp.newFolder(); val v = f(d, "Film 1.mp4", ByteArray(1)); for (n in listOf("film 1.srt", "Film 1.tr.srt", "Film 10.srt", "Film 1.txt", "baska.srt")) f(d, n, ByteArray(1))
        val s = Subtitles.find(v); assertEquals(setOf("film 1.srt", "Film 1.tr.srt"), s.map { it.name }.toSet()); assertEquals("tr", Subtitles.language(v, File(d, "Film 1.tr.srt"))); assertNull(Subtitles.language(v, File(d, "film 1.srt")))
    }
    /** Doğrudan yazılamayan USB'yi taklit eder: bütün yazmalar köprüden geçmeli. */
    @Test fun usbWritesGoThroughBridge() {
        val usb = tmp.newFolder("usb"); val a = tmp.newFolder(); var used = 0
        val old = Disk.bridge
        Disk.bridge = object : DiskBridge {
            override fun handles(f: File) = f.path.startsWith(usb.path)
            override fun mkdir(f: File): Boolean { used++; return f.mkdir() }
            override fun create(f: File): java.io.OutputStream { used++; return object : java.io.FilterOutputStream(f.outputStream()) {} }
            override fun delete(f: File): Boolean { used++; return f.deleteRecursively() }
            override fun move(from: File, to: File): Boolean { used++; return !to.exists() && from.renameTo(to) }
        }
        try {
            f(a, "k/x.txt", "yeni".toByteArray()); f(usb, "k/x.txt", "eski".toByteArray())
            FileOps.copy(listOf(File(a, "k")), usb, Conflict.REPLACE, Progress()); assertEquals("yeni", File(usb, "k/x.txt").readText()); assertTrue(used > 1)
            val e = Trash.put(listOf(File(usb, "k")), listOf(usb.path), Progress()); assertFalse(File(usb, "k").exists()); Trash.restore(e, Progress()); assertEquals("yeni", File(usb, "k/x.txt").readText())
            FileOps.move(listOf(File(usb, "k")), a, Conflict.KEEP_BOTH, Progress()); assertFalse(File(usb, "k").exists()); assertEquals("yeni", File(a, "k (1)/x.txt").readText())
            Disk.bridge = object : DiskBridge by Disk.bridge!! { override fun create(f: File) = throw NeedUsbAccess(usb.path) }
            assertThrows(NeedUsbAccess::class.java) { FileOps.copy(listOf(File(a, "k")), usb, Conflict.REPLACE, Progress()) }
        } finally { Disk.bridge = old }
    }
}
