package com.armageddon.yonetici.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class VaultItem(val id: String, val name: String, val size: Long, val originalPath: String, val addedAt: Long) {
    val kind get() = kindOf(name)
}

sealed interface PinResult {
    data object Ok : PinResult
    data class Wrong(val left: Int) : PinResult
    data class Locked(val seconds: Int) : PinResult
}

/**
 * Dosyalar rastgele bir ana anahtarla şifrelenir. Ana anahtar iki ayrı kilitle saklanır:
 * PIN'den türetilen anahtar + telefonun donanım anahtarı, ya da parmak iziyle açılan donanım anahtarı.
 */
class Vault(private val c: Context) : Secrets {
    private val sp = c.getSharedPreferences("vault", Context.MODE_PRIVATE)
    private val dir = File(c.filesDir, "vault").apply { mkdirs() }
    private val index = File(dir, "index")
    val openDir = File(c.cacheDir, "vault_open")
    @Volatile private var master: ByteArray? = null

    val exists get() = sp.contains("pinBlob")
    val unlocked get() = master != null
    val hasBiometric get() = sp.contains("bioBlob")

    private fun ByteArray.b64() = Base64.encodeToString(this, Base64.NO_WRAP)
    private fun String.unb64() = Base64.decode(this, Base64.NO_WRAP)

    private val ks: KeyStore get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun deviceKey(alias: String, auth: Boolean): SecretKey {
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256)
            .apply { if (auth) { setUserAuthenticationRequired(true); setInvalidatedByBiometricEnrollment(true) } }.build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    private fun wrap(cipher: Cipher, data: ByteArray) = (cipher.iv + cipher.doFinal(data)).b64()
    private fun encCipher(k: SecretKey) = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, k) }
    private fun decCipher(k: SecretKey, blob: ByteArray) =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, blob, 0, 12)) }

    override fun encryptSecret(s: String): String = wrap(encCipher(deviceKey("vault_device", false)), s.toByteArray())
    override fun decryptSecret(s: String): String? = runCatching {
        val b = s.unb64(); String(decCipher(deviceKey("vault_device", false), b).doFinal(b, 12, b.size - 12))
    }.getOrNull()

    fun create(pin: String) { check(!exists); val m = VaultCrypto.random(32); storePin(pin, m); master = m }

    private fun storePin(pin: String, m: ByteArray) {
        val salt = VaultCrypto.random(16)
        val iter = 210_000
        val inner = VaultCrypto.seal(VaultCrypto.derive(pin.toCharArray(), salt, iter), m)
        sp.edit().putString("salt", salt.b64()).putInt("iter", iter).putInt("pinLen", pin.length)
            .putString("pinBlob", wrap(encCipher(deviceKey("vault_device", false)), inner)).putInt("fails", 0).remove("until").commit()
    }

    fun changePin(pin: String) = storePin(pin, master ?: throw IOException("locked"))

    fun unlock(pin: String, now: Long = System.currentTimeMillis()): PinResult {
        val until = sp.getLong("until", 0)
        // Saat geri alınırsa bekleme süresi uzamasın diye üst sınır konur.
        if (until > now && until - now <= 600_000) return PinResult.Locked(((until - now + 999) / 1000).toInt())
        val blob = sp.getString("pinBlob", null)!!.unb64()
        val inner = decCipher(deviceKey("vault_device", false), blob).doFinal(blob, 12, blob.size - 12)
        val m = runCatching {
            VaultCrypto.open(VaultCrypto.derive(pin.toCharArray(), sp.getString("salt", null)!!.unb64(), sp.getInt("iter", 0)), inner)
        }.getOrNull()
        if (m != null) { sp.edit().putInt("fails", 0).remove("until").commit(); master = m; return PinResult.Ok }
        val fails = sp.getInt("fails", 0) + 1
        val e = sp.edit().putInt("fails", fails)
        if (fails >= 5) {
            val wait = minOf(30L shl minOf(fails - 5, 4), 480L)
            e.putLong("until", now + wait * 1000).commit()
            return PinResult.Locked(wait.toInt())
        }
        e.commit()
        return PinResult.Wrong(5 - fails)
    }

    /** Parmak izini açmak için BiometricPrompt'a verilecek şifreleyici. */
    fun bioEnrollCipher(): Cipher { runCatching { ks.deleteEntry("vault_bio") }; return encCipher(deviceKey("vault_bio", true)) }
    fun bioEnroll(cipher: Cipher) { sp.edit().putString("bioBlob", wrap(cipher, master ?: throw IOException("locked"))).commit() }
    fun bioRemove() { sp.edit().remove("bioBlob").commit(); runCatching { ks.deleteEntry("vault_bio") } }
    /** Telefona yeni parmak izi eklendiyse null döner ve PIN istenir. */
    fun bioUnlockCipher(): Cipher? = try {
        decCipher(ks.getKey("vault_bio", null) as SecretKey, sp.getString("bioBlob", null)!!.unb64())
    } catch (e: KeyPermanentlyInvalidatedException) { bioRemove(); null } catch (e: Exception) { null }
    fun bioUnlock(cipher: Cipher) { val b = sp.getString("bioBlob", null)!!.unb64(); master = cipher.doFinal(b, 12, b.size - 12) }

    fun lock() { master?.fill(0); master = null; clearOpened() }
    fun clearOpened() { openDir.deleteRecursively() }

    @Synchronized fun list(): List<VaultItem> {
        val m = master ?: return emptyList()
        if (!index.exists()) return emptyList()
        val a = JSONArray(String(VaultCrypto.open(m, index.readBytes())))
        return List(a.length()) { a.getJSONObject(it).run { VaultItem(getString("id"), getString("name"), getLong("size"), getString("path"), getLong("time")) } }
    }

    @Synchronized private fun save(items: List<VaultItem>) {
        val m = master ?: throw IOException("locked")
        val a = JSONArray()
        items.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("size", it.size).put("path", it.originalPath).put("time", it.addedAt)) }
        val tmp = File(dir, "index.tmp")
        tmp.writeBytes(VaultCrypto.seal(m, a.toString().toByteArray()))
        if (!tmp.renameTo(index)) throw IOException("index")
    }

    /** Dosyayı şifreler, geri okuyup doğrular, ancak ondan sonra açıktaki aslını siler. */
    fun add(sources: List<File>, p: Progress) {
        val m = master?.copyOf() ?: throw IOException("locked")
        val files = sources.flatMap { if (it.isDirectory) it.walkTopDown().filter { f -> f.isFile }.toList() else listOf(it) }
        p.total = files.sumOf { it.length() } * 2
        FileOps.ensureSpace(dir, files.sumOf { it.length() })
        for (f in files) {
            p.check(); p.file(f.name)
            val item = VaultItem(UUID.randomUUID().toString(), f.name, f.length(), f.path, System.currentTimeMillis())
            val enc = File(dir, item.id)
            try {
                f.inputStream().buffered().use { i -> enc.outputStream().use { o -> VaultCrypto.encrypt(m, i, o, p); o.fd.sync() } }
                f.inputStream().buffered().use { orig ->
                    enc.inputStream().buffered().use { i -> VaultCrypto.decrypt(m, i, CompareStream(orig), p) }
                }
                save(list() + item)
            } catch (t: Throwable) { enc.delete(); throw t }
            if (!Disk.delete(f)) throw IOException(f.path)
            p.touched += f.path
        }
        sources.filter { it.isDirectory }.forEach { s -> s.walkBottomUp().forEach { if (it.isDirectory) Disk.delete(it) }; p.touched += s.path }
    }

    fun export(items: List<VaultItem>, fallback: File, p: Progress): List<File> {
        val m = master?.copyOf() ?: throw IOException("locked")
        p.total = items.sumOf { it.size }
        return items.map { v ->
            p.check(); p.file(v.name)
            val want = File(v.originalPath).parentFile
            val dirOut = if (want != null && runCatching { Disk.mkdirs(want) }.getOrDefault(false) && (want.canWrite() || Disk.bridge?.handles(want) == true)) want else fallback.apply { mkdirs() }
            FileOps.ensureSpace(dirOut, v.size)
            val tmp = File(dirOut, ".${v.id}.part")
            val t = FileOps.freeName(dirOut, v.name)
            try {
                File(dir, v.id).inputStream().buffered().use { i -> Disk.output(tmp).use { o -> VaultCrypto.decrypt(m, i, o, p); Disk.sync(o) } }
                if (!Disk.rename(tmp, t)) throw IOException(t.path)
            } finally { if (tmp.exists()) Disk.delete(tmp) }
            save(list().filter { it.id != v.id })
            File(dir, v.id).delete()
            p.touched += t.path
            t
        }
    }

    fun delete(items: List<VaultItem>) {
        val ids = items.map { it.id }.toSet()
        save(list().filter { it.id !in ids })
        ids.forEach { File(dir, it).delete() }
    }

    /** Görüntülemek için geçici olarak çözer. Kasa kilitlenince silinir. */
    fun openTemp(v: VaultItem, p: Progress = Progress()): File {
        val m = master?.copyOf() ?: throw IOException("locked")
        val d = File(openDir, v.id).apply { mkdirs() }
        val out = File(d, v.name)
        p.total = v.size
        if (!out.exists() || out.length() != v.size)
            File(dir, v.id).inputStream().buffered().use { i -> out.outputStream().use { o -> VaultCrypto.decrypt(m, i, o, p) } }
        return out
    }

    private class CompareStream(private val orig: java.io.InputStream) : java.io.OutputStream() {
        override fun write(b: Int) { if (orig.read() != (b and 0xff)) throw IOException("verify") }
        override fun write(b: ByteArray, off: Int, len: Int) {
            val x = ByteArray(len)
            java.io.DataInputStream(orig).readFully(x)
            for (i in 0 until len) if (x[i] != b[off + i]) throw IOException("verify")
        }
    }
}
