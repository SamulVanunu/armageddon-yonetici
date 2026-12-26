package com.armageddon.yonetici

import android.security.keystore.KeyGenParameterSpec
import com.armageddon.yonetici.data.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.*
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import java.util.Date
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/** Bilgisayarda AndroidKeyStore yoktur; test için bellekte tutan bir taklit. */
private val keys = HashMap<String, Key>()
class FakeStore : KeyStoreSpi() {
    override fun engineGetKey(a: String, p: CharArray?) = keys[a]
    override fun engineDeleteEntry(a: String) { keys.remove(a) }
    override fun engineContainsAlias(a: String) = a in keys
    override fun engineLoad(s: InputStream?, p: CharArray?) {}
    override fun engineLoad(p: KeyStore.LoadStoreParameter?) {}
    override fun engineGetCertificateChain(a: String?): Array<Certificate>? = null
    override fun engineGetCertificate(a: String?): Certificate? = null
    override fun engineGetCreationDate(a: String?) = Date()
    override fun engineSetKeyEntry(a: String, k: Key, p: CharArray?, c: Array<out Certificate>?) {}
    override fun engineSetKeyEntry(a: String?, k: ByteArray?, c: Array<out Certificate>?) {}
    override fun engineSetCertificateEntry(a: String?, c: Certificate?) {}
    override fun engineAliases() = Collections.enumeration(keys.keys)
    override fun engineSize() = keys.size
    override fun engineIsKeyEntry(a: String?) = true
    override fun engineIsCertificateEntry(a: String?) = false
    override fun engineGetCertificateAlias(c: Certificate?): String? = null
    override fun engineStore(s: OutputStream?, p: CharArray?) {}
}
class FakeGen : KeyGeneratorSpi() {
    private var alias = ""
    override fun engineInit(r: SecureRandom?) {}
    override fun engineInit(p: AlgorithmParameterSpec, r: SecureRandom?) { alias = (p as KeyGenParameterSpec).keystoreAlias }
    override fun engineInit(n: Int, r: SecureRandom?) {}
    override fun engineGenerateKey(): SecretKey = SecretKeySpec(VaultCrypto.random(32), "AES").also { keys[alias] = it }
}
class FakeProvider : Provider("AndroidKeyStore", 1.0, "test") { init { put("KeyStore.AndroidKeyStore", FakeStore::class.java.name); put("KeyGenerator.AES", FakeGen::class.java.name) } }

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class VaultTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private lateinit var dir: File
    @Before fun setup() { keys.clear(); Security.removeProvider("AndroidKeyStore"); Security.addProvider(FakeProvider()); dir = File(app.cacheDir, "depo").apply { mkdirs() } }

    @Test fun addLockUnlockViewExport() {
        val v = Vault(app); v.create("4821")
        val body = VaultCrypto.random(400_000); val f = File(dir, "gizli/Özel resim.jpg").apply { parentFile!!.mkdirs(); writeBytes(body) }
        v.add(listOf(f), Progress())
        assertFalse(f.exists())
        val store = File(app.filesDir, "vault").walk().filter { it.isFile }.toList()
        assertTrue(store.isNotEmpty() && store.none { it.name.contains("resim") || String(it.readBytes(), Charsets.ISO_8859_1).contains("resim") })
        v.lock(); assertTrue(v.list().isEmpty())
        val w = Vault(app)
        assertEquals(PinResult.Wrong(4), w.unlock("1111")); assertEquals(PinResult.Ok, w.unlock("4821"))
        val item = w.list().single(); assertEquals("Özel resim.jpg", item.name)
        val t = w.openTemp(item); assertArrayEquals(body, t.readBytes())
        w.lock(); assertFalse(t.exists())
        w.unlock("4821"); w.export(w.list(), dir, Progress())
        assertArrayEquals(body, f.readBytes()); assertTrue(w.list().isEmpty())
    }
    @Test fun changePinKeepsFiles() {
        val v = Vault(app); v.create("4821"); val f = File(dir, "a.txt").apply { writeText("x") }; v.add(listOf(f), Progress()); v.changePin("99887"); v.lock()
        assertTrue(v.unlock("4821") is PinResult.Wrong); assertEquals(PinResult.Ok, v.unlock("99887")); assertEquals("x", v.openTemp(v.list()[0]).readText())
    }
    @Test fun fiveWrongTriesLock() {
        val v = Vault(app); v.create("4821"); v.lock(); val t = 1_000_000L
        repeat(4) { assertEquals(PinResult.Wrong(4 - it), v.unlock("0000", t)) }
        assertEquals(PinResult.Locked(30), v.unlock("0000", t)); assertEquals(PinResult.Locked(20), v.unlock("4821", t + 10_000)); assertEquals(PinResult.Ok, v.unlock("4821", t + 31_000))
    }
    @Test fun biometricBlob() {
        val v = Vault(app); v.create("4821"); v.bioEnroll(v.bioEnrollCipher()); v.lock()
        v.bioUnlock(v.bioUnlockCipher()!!); assertTrue(v.unlocked)
    }
    @Test fun failedAddKeepsOriginal() {
        val v = Vault(app); v.create("4821"); val f = File(dir, "b.bin").apply { writeBytes(ByteArray(900_000)) }
        assertThrows(java.util.concurrent.CancellationException::class.java) { v.add(listOf(f), Progress { it.cancelled = it.done > 100 }) }
        assertEquals(900_000, f.length()); assertTrue(v.list().isEmpty()); assertEquals(0, File(app.filesDir, "vault").listFiles()!!.count { it.name != "index" })
    }
    @Test fun serverPasswordIsNotPlain() {
        val v = Vault(app); val st = ServerStore(app, v)
        st.save(Server(name = "Ev", protocol = Protocol.SMB, host = "h", port = 445, path = "/", user = "u", password = "cokgizli"))
        assertEquals("cokgizli", ServerStore(app, v).list()[0].password)
        assertFalse(app.getSharedPreferences("servers", 0).getString("list", "")!!.contains("cokgizli"))
    }
}
