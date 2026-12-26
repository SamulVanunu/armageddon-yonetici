package com.armageddon.yonetici

import com.armageddon.yonetici.data.RarKey
import com.armageddon.yonetici.data.WrongPassword
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.Base64

/** Çözülmüş arşivi "unrar" ve "bsdtar" ile açar; ikisi de kurulu değilse uzun denemeler atlanır. */
class RarTest {
    private val dir = File(System.getenv("RARLAR") ?: "/yok")
    private fun plain(f: File, pass: String): File { val o = File.createTempFile("rar", ".rar"); RarKey.open(f, pass)!!.use { k -> o.outputStream().use { s -> var p = 0L; var n = 1; while (true) { val b = k.read(p, n); if (b.isEmpty()) break; s.write(b); p += b.size; n = if (n > 50_000) 7 else n * 3 + 1 }; assertEquals(k.length, p) } }; return o }
    private fun run(vararg c: String): Pair<Int, String> { val p = ProcessBuilder(*c).redirectErrorStream(true).start(); val t = p.inputStream.readBytes(); return p.waitFor() to String(t) }

    /** Adları da şifreli, sıkıştırılmamış küçük RAR 5. */
    @Test fun small() {
        val f = File.createTempFile("kucuk", ".rar").apply { writeBytes(Base64.getDecoder().decode("UmFyIRoHAQBGp/zWIQQAAAEPDOg2ngE1dnOQrYCHaPOac1StikVbM+9WjcH5H93/QqdGyDVSCke5e3notDvxY1pqcE2QKl1gw13R6bCwhe3mFi5zNRI8kcwGst0nrnHaIqCV1sUSYClzcyiOZnAD1tw/JDgkCqPBKnifqpE2RdTcBaTE3dluKTBQuURnI4CkaIzajSKFswLrxiaQQjwvBnlfuqpZmqqn5cArfu3YAfbn3PzHvaA+YA/pxdKhRPUlbVMOEUpDwmqHJW6/NCdtd91spoP9PZD5VwIG/W3jf7JIcNbmqIBUhrZYoq1w2g==")) }
        val t = String(plain(f, "şifre").readBytes(), Charsets.ISO_8859_1); assertTrue("not.txt" in t); assertTrue(String("merhaba dünya".toByteArray(), Charsets.ISO_8859_1) in t)
        assertTrue(runCatching { RarKey.open(f, "yanlış") }.exceptionOrNull() is WrongPassword); assertNull(RarKey.open(File.createTempFile("bos", ".rar"), "x"))
    }
    @Test fun realArchives() {
        assumeTrue(dir.isDirectory)
        for (n in dir.list()!!.filter { it.endsWith(".rar") }.sorted()) {
            val f = File(dir, n); val pass = if (n.startsWith("y")) "şifreŞ1" else "password"
            val o = plain(f, pass); val t = run("unrar", "t", "-p-", o.path); val x = java.nio.file.Files.createTempDirectory("rar").toFile(); val b = run("bsdtar", "-xf", o.path, "-C", x.path)
            println("$n unrar=${t.first} bsdtar=${b.first} ${b.second.trim()} " + if (t.first != 0) t.second.takeLast(400) else "")
            val want = java.nio.file.Files.createTempDirectory("rar").toFile(); assertEquals(0, run("unrar", "x", "-y", "-idq", "-p$pass", f.path, want.path + "/").first)
            fun tree(d: File) = d.walk().filter { it.isFile }.associate { it.relativeTo(d).path to it.readBytes().toList().hashCode() }
            assertEquals(n, tree(want), tree(x)); assertTrue(tree(x).isNotEmpty())
            if (n != "rar5-crc.rar") { val w = runCatching { plain(f, "yanlış") }.exceptionOrNull(); println("  yanlış parola: $w") }
        }
    }
}
