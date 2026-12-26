package com.armageddon.yonetici

import com.armageddon.yonetici.data.*
import com.armageddon.yonetici.ui.decodeText
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class CoreTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var a: File
    private lateinit var b: File
    @Before fun setup() { a = tmp.newFolder("a"); b = tmp.newFolder("b") }
    private fun f(dir: File, name: String, text: String = name) = File(dir, name).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun noTemp() = assertTrue(tmp.root.walk().none { it.name.endsWith(".part") || it.name.endsWith(".ren") })

    @Test fun copyKeepsSourceAndContent() {
        f(a, "k/x.txt", "1"); f(a, "k/alt/y.txt", "2")
        FileOps.copy(listOf(File(a, "k")), b, Conflict.KEEP_BOTH, Progress())
        assertEquals("2", File(b, "k/alt/y.txt").readText()); assertTrue(File(a, "k/x.txt").exists()); noTemp()
    }
    @Test fun copyInSameFolderMakesNewCopy() {
        f(a, "x.txt", "1")
        FileOps.copy(listOf(File(a, "x.txt")), a, Conflict.REPLACE, Progress())
        assertEquals("1", File(a, "x (1).txt").readText()); assertEquals("1", File(a, "x.txt").readText())
    }
    @Test fun conflictModes() {
        f(a, "x.txt", "new"); f(b, "x.txt", "old")
        val s = listOf(File(a, "x.txt"))
        assertEquals(1, FileOps.conflicts(s, b).size)
        FileOps.copy(s, b, Conflict.SKIP, Progress()); assertEquals("old", File(b, "x.txt").readText())
        FileOps.copy(s, b, Conflict.KEEP_BOTH, Progress()); assertEquals("new", File(b, "x (1).txt").readText())
        FileOps.copy(s, b, Conflict.REPLACE, Progress()); assertEquals("new", File(b, "x.txt").readText())
    }
    @Test fun moveWithSkipNeverLosesFile() {
        f(a, "k/x.txt", "new"); f(a, "k/z.txt", "z"); f(b, "k/x.txt", "old")
        FileOps.move(listOf(File(a, "k")), b, Conflict.SKIP, Progress())
        assertEquals("old", File(b, "k/x.txt").readText()); assertEquals("new", File(a, "k/x.txt").readText()); assertEquals("z", File(b, "k/z.txt").readText())
    }
    @Test fun moveMergesFolders() {
        f(a, "k/x.txt", "new"); f(b, "k/x.txt", "old"); f(b, "k/w.txt", "w")
        FileOps.move(listOf(File(a, "k")), b, Conflict.REPLACE, Progress())
        assertEquals("new", File(b, "k/x.txt").readText()); assertEquals("w", File(b, "k/w.txt").readText()); assertFalse(File(a, "k").exists())
    }
    @Test fun moveToSameFolderDoesNothing() {
        f(a, "x.txt", "1"); FileOps.move(listOf(File(a, "x.txt")), a, Conflict.REPLACE, Progress())
        assertEquals("1", File(a, "x.txt").readText()); assertEquals(1, a.list()!!.size)
    }
    @Test fun folderIntoItselfRefused() {
        f(a, "k/alt/y.txt")
        for (op in listOf<(List<File>, File) -> Unit>({ s, d -> FileOps.copy(s, d, Conflict.REPLACE, Progress()) }, { s, d -> FileOps.move(s, d, Conflict.REPLACE, Progress()) }))
            assertThrows(IntoItselfException::class.java) { op(listOf(File(a, "k")), File(a, "k/alt")) }
        assertTrue(File(a, "k/alt/y.txt").exists())
        // Adı benzeyen kardeş klasör engellenmemeli.
        File(a, "k2").mkdir(); FileOps.copy(listOf(File(a, "k")), File(a, "k2"), Conflict.KEEP_BOTH, Progress()); assertTrue(File(a, "k2/k/alt/y.txt").exists())
    }
    @Test fun cancelLeavesOldFileIntact() {
        File(a, "big").writeBytes(ByteArray(5_000_000)); f(b, "big", "old")
        val p = Progress { it.cancelled = it.done > 0 }
        assertThrows(CancellationException::class.java) { FileOps.copy(listOf(File(a, "big")), b, Conflict.REPLACE, p) }
        assertEquals("old", File(b, "big").readText()); noTemp()
    }
    @Test fun renameRules() {
        f(a, "x.txt"); f(a, "y.txt")
        assertThrows(FileAlreadyExistsException::class.java) { FileOps.rename(File(a, "x.txt"), "y.txt") }
        FileOps.rename(File(a, "x.txt"), "X.txt"); assertTrue("X.txt" in a.list()!!)
        assertFalse(isValidName("a/b")); assertFalse(isValidName("..")); assertFalse(isValidName(" ")); assertTrue(isValidName("Özgeçmiş (2).pdf"))
    }
    @Test fun trashRoundTrip() {
        f(a, "k/x.txt", "1"); val roots = listOf(a.path)
        val e = Trash.put(listOf(File(a, "k")), roots, Progress())
        assertFalse(File(a, "k").exists()); assertEquals(1, Trash.list(roots).size); assertEquals(File(a, "k").path, Trash.list(roots)[0].originalPath)
        f(a, "k/yeni.txt")
        Trash.restore(e, Progress())
        assertEquals("1", File(a, "k (1)/x.txt").readText()); assertTrue(File(a, "k/yeni.txt").exists()); assertEquals(0, Trash.list(roots).size)
    }
    @Test fun trashPurgeOnlyOld() {
        f(a, "x.txt"); val roots = listOf(a.path); Trash.put(listOf(File(a, "x.txt")), roots, Progress())
        val now = System.currentTimeMillis()
        assertEquals(0, Trash.purgeOld(roots, 30, now + 29 * 86_400_000L)); assertEquals(0, Trash.purgeOld(roots, 0, now + 999 * 86_400_000L)); assertEquals(1, Trash.purgeOld(roots, 30, now + 31 * 86_400_000L))
    }
    @Test fun zipRoundTripTurkish() {
        f(a, "k/şöğüıİ.txt", "içerik"); File(a, "k/boş").mkdir()
        ZipOps.create(listOf(File(a, "k")), File(a, "o.zip"), Progress())
        Archives.extract(File(a, "o.zip"), null, File(b, "o"), emptySet(), "", Progress())
        assertEquals("içerik", File(b, "o/k/şöğüıİ.txt").readText()); assertTrue(File(b, "o/k/boş").isDirectory); noTemp()
    }
    @Test fun zipCannotEscape() {
        ZipOutputStream(File(a, "e.zip").outputStream()).use { it.putNextEntry(ZipEntry("../../kotu.txt")); it.write(1); it.closeEntry() }
        assertThrows(Exception::class.java) { Archives.extract(File(a, "e.zip"), null, File(b, "o"), emptySet(), "", Progress()) }
        assertTrue(tmp.root.walk().none { it.name == "kotu.txt" })
    }
    @Test fun searchIgnoresCaseAndTurkishLetters() {
        f(a, "alt/Fatura Kasım.pdf"); f(a, "IŞIK.txt"); f(a, ".gizli/kasim.txt"); f(a, Trash.DIR + "/kasim.txt")
        fun s(q: String, h: Boolean = false) = ArrayList<String>().also { l -> Finder.search(listOf(a), q, h, { true }) { l += it.name; true } }
        assertEquals(listOf("Fatura Kasım.pdf"), s("kasim")); assertEquals(listOf("IŞIK.txt"), s("ışık")); assertEquals(listOf("IŞIK.txt"), s("isik")); assertEquals(listOf("Fatura Kasım.pdf"), s(".pdf")); assertEquals(2, s("KASIM", true).size)
    }
    @Test fun duplicatesNeedSameContent() {
        val x = ByteArray(200_000) { (it % 7).toByte() }; val y = x.copyOf().also { it[199_999] = 99 }
        File(a, "1").writeBytes(x); File(a, "2").writeBytes(x); File(a, "3").writeBytes(y); f(a, "4", "tek")
        val g = Finder.duplicates(a.listFiles()!!.map { FileItem.from(it) }, { true })
        assertEquals(1, g.size); assertEquals(setOf("1", "2"), g[0].map { it.name }.toSet())
    }
    @Test fun vaultCryptoSizes() {
        val key = VaultCrypto.random(32)
        for (n in listOf(0, 1, 65_535, 65_536, 65_537, 131_072, 300_001)) {
            val d = VaultCrypto.random(n); val e = ByteArrayOutputStream().also { VaultCrypto.encrypt(key, ByteArrayInputStream(d), it) }.toByteArray()
            assertArrayEquals(d, ByteArrayOutputStream().also { VaultCrypto.decrypt(key, ByteArrayInputStream(e), it) }.toByteArray())
        }
    }
    @Test fun vaultDetectsTamperAndTruncation() {
        val key = VaultCrypto.random(32); val e = ByteArrayOutputStream().also { VaultCrypto.encrypt(key, ByteArrayInputStream(VaultCrypto.random(200_000)), it) }.toByteArray()
        fun dec(b: ByteArray, k: ByteArray = key) { VaultCrypto.decrypt(k, ByteArrayInputStream(b), ByteArrayOutputStream()) }
        assertThrows(Exception::class.java) { dec(e.copyOf().also { it[70_000] = (it[70_000] + 1).toByte() }) }
        assertThrows(Exception::class.java) { dec(e.copyOf(12 + 65_552)) }
        assertThrows(Exception::class.java) { dec(e.copyOf(12)) }
        assertThrows(Exception::class.java) { dec(e, VaultCrypto.random(32)) }
    }
    @Test fun sizesAndSorting() {
        val tr = Locale.forLanguageTag("tr")
        assertEquals("1,2 MB", formatSize(1_200_000, tr)); assertEquals("256 GB", formatSize(256_000_000_000, tr)); assertEquals("1 GB", formatSize(999_900_000, tr)); assertEquals("512 B", formatSize(512, tr))
        fun i(n: String, d: Boolean = false, s: Long = 0) = FileItem("/$n", n, d, s, 0)
        assertEquals(listOf("z", "dosya2", "dosya10"), sortItems(listOf(i("dosya10"), i("dosya2"), i("z", true)), Sort()).map { it.name })
        assertEquals(listOf("b", "a"), sortItems(listOf(i("a", s = 1), i("b", s = 2)), Sort(SortBy.SIZE, true)).map { it.name })
        assertEquals(128_000_000_000, Volumes.advertised(113_000_000_000))
    }
    @Test fun oldTurkishTextFile() {
        assertEquals("çığ", decodeText("çığ".toByteArray(charset("windows-1254")))); assertEquals("çığ", decodeText("çığ".toByteArray()))
        assertEquals("ç", decodeText("çı".toByteArray().copyOf(3), true))
    }
    @Test fun remoteNamesAreChecked() {
        assertFalse(isSafeRemoteName("../x")); assertFalse(isSafeRemoteName("..")); assertFalse(isSafeRemoteName("a\r\nDELE b")); assertTrue(isSafeRemoteName("Tatil 2026.mp4"))
        assertEquals("/a/b", RemoteOps.join("/a", "b")); assertEquals("/b", RemoteOps.join("/", "b"))
    }
    @Test fun remoteTransferKeepsBothSides() {
        val disk = tmp.newFolder("srv")
        val fs = object : RemoteFs {
            override fun list(path: String) = File(disk, path).listFiles()!!.map { RemoteItem(it.name, it.isDirectory, it.length(), 0) }
            override fun download(path: String, out: java.io.OutputStream) { File(disk, path).inputStream().use { it.copyTo(out) } }
            override fun upload(path: String, input: java.io.InputStream, size: Long) { File(disk, path).outputStream().use { input.copyTo(it) } }
            override fun mkdir(path: String) { File(disk, path).mkdir() }
            override fun delete(path: String, isDir: Boolean) { File(disk, path).deleteRecursively() }
            override fun close() {}
        }
        f(disk, "x.txt", "sunucu"); f(a, "x.txt", "telefon"); f(a, "k/y.txt", "y")
        RemoteOps.upload(fs, listOf(File(a, "x.txt"), File(a, "k")), "/", Progress())
        assertEquals("sunucu", File(disk, "x.txt").readText()); assertEquals("telefon", File(disk, "x (1).txt").readText()); assertEquals("y", File(disk, "k/y.txt").readText())
        RemoteOps.download(fs, "/", fs.list("/").filter { it.name != "x (1).txt" }, a, Progress())
        assertEquals("telefon", File(a, "x.txt").readText()); assertEquals("sunucu", File(a, "x (1).txt").readText()); assertEquals("y", File(a, "k (1)/y.txt").readText())
    }
}
