package com.armageddon.yonetici.data

import org.bouncycastle.crypto.CryptoException
import org.bouncycastle.crypto.agreement.jpake.JPAKEParticipant
import org.bouncycastle.crypto.agreement.jpake.JPAKEPrimeOrderGroups
import org.bouncycastle.crypto.agreement.jpake.JPAKERound1Payload
import org.bouncycastle.crypto.agreement.jpake.JPAKERound2Payload
import org.bouncycastle.crypto.agreement.jpake.JPAKERound3Payload
import org.bouncycastle.crypto.digests.SHA256Digest
import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.math.BigInteger
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class WrongCode : IOException("wrong code")
class RemoteNoSpace : IOException("remote no space")

/**
 * Telefondan TV'ye aktarım. İki taraf ekrandaki 6 haneli kodu J-PAKE ile doğrular: kod ağdan geçmez,
 * dinleyen biri sonradan deneyerek bulamaz. Çıkan anahtarla bütün veri AES-GCM ile şifrelenir.
 */
class Channel private constructor(private val i: DataInputStream, private val o: DataOutputStream, sendKey: ByteArray, readKey: ByteArray) {
    private val sk = SecretKeySpec(sendKey, "AES")
    private val rk = SecretKeySpec(readKey, "AES")
    private var sn = 0L
    private var rn = 0L

    private fun nonce(n: Long) = GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putLong(n).array())
    fun send(type: Char, data: ByteArray, len: Int = data.size) {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, sk, nonce(sn++)); updateAAD(byteArrayOf(type.code.toByte())) }
        val e = c.doFinal(data, 0, len)
        o.writeByte(type.code); o.writeInt(e.size); o.write(e)
        if (type != 'D') o.flush()
    }
    fun read(): Pair<Char, ByteArray> {
        val t = i.readByte()
        val n = i.readInt()
        if (n !in 16..MAX) throw IOException("frame")
        val b = ByteArray(n).also { i.readFully(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, rk, nonce(rn++)); updateAAD(byteArrayOf(t)) }
        return t.toInt().toChar() to c.doFinal(b)
    }

    companion object {
        private const val MAX = 4 * 1024 * 1024
        private val MAGIC = "AKT1".toByteArray()

        private fun DataOutputStream.nums(vararg v: BigInteger) { writeInt(v.size); v.forEach { val b = it.toByteArray(); writeInt(b.size); write(b) } }
        private fun DataInputStream.nums(count: Int): List<BigInteger> {
            if (readInt() != count) throw IOException("handshake")
            return List(count) { val n = readInt(); if (n !in 1..1024) throw IOException("handshake"); BigInteger(ByteArray(n).also { readFully(it) }) }
        }

        fun open(input: InputStream, output: OutputStream, code: String, tv: Boolean): Channel {
            val i = DataInputStream(input.buffered(1 shl 16)); val o = DataOutputStream(output.buffered(1 shl 16))
            o.write(MAGIC); o.flush()
            if (!ByteArray(4).also { i.readFully(it) }.contentEquals(MAGIC)) throw IOException("not armageddon")
            val me = if (tv) "tv" else "phone"; val other = if (tv) "phone" else "tv"
            val p = JPAKEParticipant(me, code.toCharArray(), JPAKEPrimeOrderGroups.NIST_2048, SHA256Digest(), SecureRandom())
            try {
                val a = p.createRound1PayloadToSend()
                o.nums(a.gx1, a.gx2, a.knowledgeProofForX1[0], a.knowledgeProofForX1[1], a.knowledgeProofForX2[0], a.knowledgeProofForX2[1]); o.flush()
                i.nums(6).let { p.validateRound1PayloadReceived(JPAKERound1Payload(other, it[0], it[1], arrayOf(it[2], it[3]), arrayOf(it[4], it[5]))) }
                val b = p.createRound2PayloadToSend()
                o.nums(b.a, b.knowledgeProofForX2s[0], b.knowledgeProofForX2s[1]); o.flush()
                i.nums(3).let { p.validateRound2PayloadReceived(JPAKERound2Payload(other, it[0], arrayOf(it[1], it[2]))) }
                val k = p.calculateKeyingMaterial()
                // Önce telefon kanıtlar. TV yanlış kodda kendi kanıtını hiç göndermez.
                if (tv) { val mine = p.createRound3PayloadToSend(k).macTag; p.validateRound3PayloadReceived(JPAKERound3Payload(other, i.nums(1)[0]), k); o.nums(mine); o.flush() }
                else {
                    o.nums(p.createRound3PayloadToSend(k).macTag); o.flush()
                    val tag = try { i.nums(1)[0] } catch (e: java.io.EOFException) { throw WrongCode() } catch (e: java.net.SocketException) { throw WrongCode() }
                    p.validateRound3PayloadReceived(JPAKERound3Payload(other, tag), k)
                }
                fun key(dir: String) = MessageDigest.getInstance("SHA-256").digest(k.toByteArray() + "armageddon $dir".toByteArray())
                return Channel(i, o, key(if (tv) "tv" else "phone"), key(if (tv) "phone" else "tv"))
            } catch (e: CryptoException) { throw WrongCode() }
        }
    }
}

object Transfer {
    const val SERVICE = "_armageddon._tcp."
    private const val BLOCK = 256 * 1024

    private class Out(val file: File, val rel: String)

    fun send(host: String, port: Int, code: String, items: List<File>, p: Progress) {
        val list = items.flatMap { r -> if (r.isDirectory) r.walkTopDown().filter { it.isFile }.map { Out(it, r.name + "/" + it.relativeTo(r).path) }.toList() else listOf(Out(r, r.name)) }
        p.total = list.sumOf { it.file.length() }
        Socket().use { s ->
            s.connect(InetSocketAddress(host, port), 8000)
            s.soTimeout = 30_000; s.tcpNoDelay = true
            val ch = Channel.open(s.getInputStream(), s.getOutputStream(), code, tv = false)
            val a = JSONArray(); list.forEach { a.put(JSONObject().put("n", it.rel).put("s", it.file.length()).put("m", it.file.lastModified())) }
            ch.send('H', JSONObject().put("files", a).toString().toByteArray())
            expectOk(ch)
            val b = ByteArray(BLOCK)
            for (x in list) {
                p.file(x.file.name)
                var left = x.file.length()
                x.file.inputStream().use { i ->
                    while (left > 0) {
                        p.check()
                        val n = i.read(b, 0, minOf(left, BLOCK.toLong()).toInt())
                        if (n < 0) throw IOException(x.file.name)
                        ch.send('D', b, n); left -= n; p.add(n.toLong())
                    }
                }
                ch.send('E', ByteArray(0))
            }
            s.soTimeout = 120_000
            expectOk(ch)
        }
    }
    private fun expectOk(ch: Channel) {
        val (t, d) = ch.read()
        if (t == 'K') return
        throw if (String(d) == "space") RemoteNoSpace() else IOException(String(d))
    }

    /** Gelen dosyaları [dest] içine yazar. Ad çakışırsa yanına yeni adla koyar. */
    fun receive(ch: Channel, dest: File, p: Progress, onFile: (index: Int, name: String, size: Long, done: Long, finished: Boolean) -> Unit) {
        val (t, d) = ch.read()
        if (t != 'H') throw IOException("header")
        val a = JSONObject(String(d)).getJSONArray("files")
        val files = List(a.length()) { a.getJSONObject(it) }
        p.total = files.sumOf { it.getLong("s").also { n -> if (n < 0) throw IOException("size") } }
        if (!Disk.mkdirs(dest)) throw IOException(dest.path)
        try { FileOps.ensureSpace(dest, p.total) } catch (e: NoSpaceException) { ch.send('X', "space".toByteArray()); throw e }
        ch.send('K', ByteArray(0))
        val tops = HashMap<String, String>()
        files.forEachIndexed { n, j ->
            val parts = j.getString("n").split('/', '\\').filter { it.isNotEmpty() }.map { s -> s.map { if (it in ":*?\"<>|" || it < ' ') '_' else it }.joinToString("") }
            if (parts.isEmpty() || parts.any { it == "." || it == ".." }) throw IOException("bad name")
            val top = tops.getOrPut(if (parts.size > 1) parts[0] else "$n/${parts[0]}") { FileOps.freeName(dest, parts[0], parts.size > 1).name }
            val out = File(dest, (listOf(top) + parts.drop(1)).joinToString("/"))
            val dir = out.parentFile!!
            if (!Disk.mkdirs(dir)) throw IOException(dir.path)
            val size = j.getLong("s"); val tmp = File(dir, ".${System.nanoTime()}.part")
            var done = 0L
            onFile(n, out.name, size, 0, false)
            try {
                Disk.output(tmp).use { o ->
                    while (true) {
                        p.check()
                        val (k, b) = ch.read()
                        if (k == 'E') break
                        if (k != 'D' || done + b.size > size) throw IOException("data")
                        o.write(b); done += b.size; p.add(b.size.toLong()); onFile(n, out.name, size, done, false)
                    }
                    Disk.sync(o)
                }
                if (done != size) throw IOException("short")
                if (!Disk.rename(tmp, out)) throw IOException(out.path)
            } finally { if (tmp.exists()) Disk.delete(tmp) }
            if (j.optLong("m") > 0) out.setLastModified(j.getLong("m"))
            p.touched += out.path
            onFile(n, out.name, size, size, true)
        }
        ch.send('K', ByteArray(0))
    }
}
