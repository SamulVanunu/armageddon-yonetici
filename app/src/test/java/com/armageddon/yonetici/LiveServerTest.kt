package com.armageddon.yonetici

import com.armageddon.yonetici.data.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Yalnız CANLI_SUNUCU=1 verilince, bu makinedeki deneme sunucularına bağlanır. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35], application = android.app.Application::class)
class LiveServerTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun trip(s: Server, base: String) {
        assumeTrue(System.getenv("CANLI_SUNUCU") == "1")
        val a = tmp.newFolder(); val b = tmp.newFolder(); val body = ByteArray(3_000_000) { (it * 31).toByte() }
        File(a, "Klasör/Işık.bin").apply { parentFile!!.mkdirs(); writeBytes(body) }
        openRemote(s).use { fs ->
            RemoteOps.upload(fs, listOf(File(a, "Klasör")), base, Progress())
            val dir = fs.list(base).single { it.name == "Klasör" }; assertTrue(dir.isDir)
            assertEquals(3_000_000L, fs.list("$base/Klasör").single().size)
            RemoteOps.download(fs, base, listOf(dir), b, Progress())
            assertArrayEquals(body, File(b, "Klasör/Işık.bin").readBytes())
            fs.delete("$base/Klasör", true); assertTrue(fs.list(base).none { it.name == "Klasör" })
        }
        assertThrows(AuthException::class.java) { openRemote(s.copy(password = "yanlis")).use { it.list(base) } }
    }
    private fun srv(p: Protocol, port: Int) = Server(name = "t", protocol = p, host = "127.0.0.1", port = port, path = "/", user = "deneme", password = "sifre")
    @Test fun ftp() = trip(srv(Protocol.FTP, 2121), "")
    @Test fun smb() = trip(srv(Protocol.SMB, 4445), "/paylas")
    @Test fun smbShares() { assumeTrue(System.getenv("CANLI_SUNUCU") == "1"); openRemote(srv(Protocol.SMB, 445)).use { assertTrue(it.list("/").any { x -> x.name == "paylas" && x.isDir }) } }

    /** Çalışan bir TV'ye gönderir: CANLI_TV=adres:port:kod, CANLI_DOSYA=yol */
    @Test fun sendToTv() {
        val t = System.getenv("CANLI_TV"); org.junit.Assume.assumeTrue(t != null)
        val (h, p, k) = t!!.split(':')
        try { com.armageddon.yonetici.data.Transfer.send(h, p.toInt(), if (k == "000000") "111111" else "000000", listOf(java.io.File(System.getenv("CANLI_DOSYA"))), com.armageddon.yonetici.data.Progress()); org.junit.Assert.fail() } catch (_: com.armageddon.yonetici.data.WrongCode) {}
        com.armageddon.yonetici.data.Transfer.send(h, p.toInt(), k, listOf(java.io.File(System.getenv("CANLI_DOSYA"))), com.armageddon.yonetici.data.Progress())
    }
}
