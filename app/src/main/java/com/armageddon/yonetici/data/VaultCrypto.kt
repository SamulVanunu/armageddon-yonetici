package com.armageddon.yonetici.data

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Kasa dosya biçimi: "AKS1" + 8 bayt rastgele ön ek + 64 KB'lık AES-256-GCM parçaları.
 * Her parça sıra numarasını ve son parça olup olmadığını doğrular; kesilen ya da değiştirilen dosya açılmaz.
 */
object VaultCrypto {
    private val MAGIC = "AKS1".toByteArray()
    private const val CHUNK = 64 * 1024
    private const val TAG = 16
    private val rnd = SecureRandom()

    fun random(n: Int) = ByteArray(n).also { rnd.nextBytes(it) }

    fun derive(pin: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin, salt, iterations, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        catch (e: java.security.NoSuchAlgorithmException) { deriveOld(pin, salt, iterations) } finally { spec.clearPassword() }
    }

    /** Android 7'de sistem bu yöntemi sunmaz; aynı sonucu veren kitaplık sürümü kullanılır. */
    fun deriveOld(pin: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val g = org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator(org.bouncycastle.crypto.digests.SHA256Digest())
        g.init(org.bouncycastle.crypto.PBEParametersGenerator.PKCS5PasswordToUTF8Bytes(pin), salt, iterations)
        return (g.generateDerivedMacParameters(256) as org.bouncycastle.crypto.params.KeyParameter).key
    }

    private fun cipher(mode: Int, key: ByteArray, nonce: ByteArray) =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce)) }

    fun seal(key: ByteArray, data: ByteArray): ByteArray { val n = random(12); return n + cipher(Cipher.ENCRYPT_MODE, key, n).doFinal(data) }
    fun open(key: ByteArray, data: ByteArray): ByteArray =
        cipher(Cipher.DECRYPT_MODE, key, data.copyOf(12)).doFinal(data, 12, data.size - 12)

    private fun nonce(prefix: ByteArray, i: Int) = ByteBuffer.allocate(12).put(prefix).putInt(i).array()

    fun encrypt(key: ByteArray, input: InputStream, out: OutputStream, p: Progress = Progress()) {
        val prefix = random(8)
        out.write(MAGIC); out.write(prefix)
        var cur = input.readFull(CHUNK)
        var i = 0
        while (true) {
            p.check()
            val next = if (cur.size == CHUNK) input.readFull(CHUNK) else ByteArray(0)
            val last = next.isEmpty()
            val c = cipher(Cipher.ENCRYPT_MODE, key, nonce(prefix, i))
            c.updateAAD(byteArrayOf(if (last) 1 else 0))
            out.write(c.doFinal(cur))
            p.add(cur.size.toLong())
            if (last) break
            cur = next
            if (++i < 0) throw IOException("too large")
        }
    }

    fun decrypt(key: ByteArray, input: InputStream, out: OutputStream, p: Progress = Progress()) {
        val head = ByteArray(12)
        try { DataInputStream(input).readFully(head) } catch (e: EOFException) { throw IOException("corrupt") }
        if (!head.copyOf(4).contentEquals(MAGIC)) throw IOException("corrupt")
        val prefix = head.copyOfRange(4, 12)
        var cur = input.readFull(CHUNK + TAG)
        var i = 0
        while (true) {
            p.check()
            if (cur.size < TAG) throw IOException("corrupt")
            val next = if (cur.size == CHUNK + TAG) input.readFull(CHUNK + TAG) else ByteArray(0)
            val last = next.isEmpty()
            val c = cipher(Cipher.DECRYPT_MODE, key, nonce(prefix, i++))
            c.updateAAD(byteArrayOf(if (last) 1 else 0))
            val plain = c.doFinal(cur)
            out.write(plain); p.add(plain.size.toLong())
            if (last) break
            cur = next
        }
    }

    private fun InputStream.readFull(n: Int): ByteArray {
        val b = ByteArray(n)
        var off = 0
        while (off < n) { val r = read(b, off, n - off); if (r < 0) break; off += r }
        return if (off == n) b else b.copyOf(off)
    }
}
