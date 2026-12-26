package com.armageddon.yonetici.data

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.zip.CRC32
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Şifreli RAR'ı şifresizmiş gibi okutur. Sıkıştırmayı libarchive çözer ama şifreyi bilmez; burada başlıklar şifresiz
 * hâle getirilip veri okunurken AES ile çözülür. Diske ikinci bir arşiv yazılmaz.
 * Biçim: RAR 5 (AES-256) ve RAR 3/4 (AES-128). Çok parçalı şifreli arşivler desteklenmez.
 */
class RarKey private constructor(private val f: RandomAccessFile, private val exact: Boolean) : Closeable {
    /** Çözülmüş arşivin bir dilimi: ya bellekteki başlık ya da dosyadaki veri. */
    private class Part(val at: Long, val len: Long, val bytes: ByteArray?, val off: Long, val key: ByteArray?, val iv: ByteArray?)
    private val parts = ArrayList<Part>()
    private var size = 0L
    /** RAR 5'te parola, dosya özetinin içine de karışır; açılan veriyi doğrulamak için saklanır. */
    class Sum(val key: ByteArray, val want: Int)
    val sums = ArrayList<Sum?>()

    private fun put(b: ByteArray) { parts += Part(size, b.size.toLong(), b, 0, null, null); size += b.size }
    private fun put(off: Long, len: Long, key: ByteArray?, iv: ByteArray?) { if (len > 0) { parts += Part(size, len, null, off, key, iv); size += len } }

    /** [pos] konumundan en çok [max] bayt; sonda boş dizi. */
    fun read(pos: Long, max: Int): ByteArray {
        if (pos >= size) return ByteArray(0)
        var lo = 0; var hi = parts.size - 1
        while (lo < hi) { val m = (lo + hi + 1) / 2; if (parts[m].at <= pos) lo = m else hi = m - 1 }
        val p = parts[lo]; val rel = pos - p.at; val n = minOf(max.toLong(), p.len - rel).toInt()
        if (p.bytes != null) return p.bytes.copyOfRange(rel.toInt(), rel.toInt() + n)
        return if (p.key == null) at(p.off + rel, n) else open(p.off, p.key, p.iv!!, rel, n)
    }
    /** CBC'de her öbek yalnız bir öncekine bağlıdır; ortadan başlamak için önceki 16 bayt yeter. */
    private fun open(off: Long, key: ByteArray, iv: ByteArray, rel: Long, n: Int): ByteArray {
        val from = rel / 16 * 16; val upto = (rel + n + 15) / 16 * 16
        val out = aes(key, if (from == 0L) iv else at(off + from - 16, 16), at(off + from, (upto - from).toInt()))
        return out.copyOfRange((rel - from).toInt(), (rel - from).toInt() + n)
    }
    /** RAR 5 sıkıştırılmış verinin dolgu baytları sayılmadan gerçek boyu. libarchive fazladan baytı bozuk öbek sanır. */
    private fun packed(off: Long, len: Long, key: ByteArray, iv: ByteArray): Long {
        var p = 0L
        while (p + 3 <= len) {
            val h = open(off, key, iv, p, minOf(5L, len - p).toInt()); val fl = h[0].toInt() and 0xff; val n = (fl shr 3 and 3) + 1
            if (n > 3 || h.size < 2 + n) return len
            var z = 0; var x = fl xor 0x5a; for (i in 0 until n) { val b = h[2 + i].toInt() and 0xff; z = z or (b shl 8 * i); x = x xor b }
            if (x != h[1].toInt() and 0xff) return len
            p += 2 + n + z; if (fl and 0x40 != 0) return minOf(p, len)
        }
        return len
    }
    val length get() = size
    override fun close() = f.close()

    private fun at(off: Long, n: Int): ByteArray { val b = ByteArray(n); f.seek(off); try { f.readFully(b) } catch (e: java.io.EOFException) { throw IOException("rar: kesik") }; return b }

    // ---- RAR 5
    private class Cur(val b: ByteArray, var i: Int = 0) {
        fun v(): Long { var r = 0L; var s = 0; while (true) { if (i >= b.size || s > 63) throw IOException("rar"); val x = b[i++].toInt(); r = r or ((x and 0x7f).toLong() shl s); if (x and 0x80 == 0) return r; s += 7 } }
        fun take(n: Int): ByteArray { if (n < 0 || n > b.size - i) throw IOException("rar"); return b.copyOfRange(i, i + n).also { i += n } }
    }
    private class Key5(val key: ByteArray, val sum: ByteArray, val check: ByteArray)
    private val keys5 = HashMap<String, Key5>()
    private fun key5(pass: String, salt: ByteArray, log: Int): Key5 = keys5.getOrPut("$log:" + salt.joinToString(",")) {
        if (log > 24) throw IOException("rar kdf")
        // PBKDF2; standart anahtardan sonra 16 ve 32 adım daha sürdürülüp özet ve parola denetimi değerleri elde edilir.
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(pass.toByteArray().let { if (it.isEmpty()) ByteArray(1) else it }, "HmacSHA256")) }
        var u = mac.doFinal(salt + byteArrayOf(0, 0, 0, 1)); val t = u.copyOf()
        fun go(n: Int): ByteArray { repeat(n) { u = mac.doFinal(u); for (i in t.indices) t[i] = (t[i].toInt() xor u[i].toInt()).toByte() }; return t.copyOf() }
        val k = go((1 shl log) - 1); val s = go(16); val c = go(16)
        val check = ByteArray(8); for (i in c.indices) check[i % 8] = (check[i % 8].toInt() xor c[i].toInt()).toByte()
        Key5(k, s, check)
    }
    private fun verify(k: Key5, stored: ByteArray) {
        val v = stored.copyOf(8)
        // Denetim değerinin kendisi bozuksa ona bakılmaz.
        if (MessageDigest.getInstance("SHA-256").digest(v).copyOf(4).contentEquals(stored.copyOfRange(8, 12)) && !v.contentEquals(k.check)) throw WrongPassword()
    }

    private var solid = false
    private fun five(pass: String) {
        put(SIG5); var pos = 8L; var hk: ByteArray? = null; val end = f.length()
        while (pos < end) {
            val head: ByteArray; val iv: ByteArray?
            if (hk != null) {
                if (end - pos < 32) break
                val v = at(pos, 16); val first = aes(hk, v, at(pos + 16, 16)); val c = Cur(first, 4); val n = c.v().toInt()
                if (n !in 1..MAX) throw WrongPassword()
                val whole = (c.i + n + 15) / 16 * 16; if (pos + 16 + whole > end) throw WrongPassword()
                head = aes(hk, v, at(pos + 16, whole)).copyOf(c.i + n); iv = v; pos += 16 + whole
            } else {
                val c = Cur(at(pos, minOf(12L, end - pos).toInt()), 4); val n = c.v().toInt(); if (n !in 1..MAX) throw IOException("rar")
                head = at(pos, c.i + n); iv = null; pos += c.i + n
            }
            if (crc(head, 4) != le32(head, 0)) throw if (iv != null) WrongPassword() else IOException("rar crc")
            val c = Cur(head, 4); c.v(); val type = c.v().toInt(); val flags = c.v()
            if (type == 4) {
                c.v(); val ef = c.v(); val log = c.take(1)[0].toInt() and 0xff; val k = key5(pass, c.take(16), log)
                if (ef and 1L != 0L) verify(k, c.take(12)); hk = k.key; continue
            }
            val extra = if (flags and 1 != 0L) c.v().toInt() else 0; val data = if (flags and 2 != 0L) c.v() else 0L
            if (extra < 0 || extra > head.size - c.i || data < 0 || data > end - pos) throw IOException("rar")
            when (type) {
                1 -> { val af = Cur(head, c.i).v(); if (af and 1L != 0L) throw LockedRar(); solid = af and 4L != 0L; put(head) }
                2 -> file5(head, c, flags, extra, data, pos, pass)
                5 -> { put(head); return }
                // Hizmet kayıtları (yorum, hızlı açma, kurtarma) dosya çıkarmak için gerekmez.
                else -> if (flags and 4L == 0L && type != 3) throw IOException("rar tür $type")
            }
            pos += data
        }
    }
    private fun file5(head: ByteArray, c: Cur, flags: Long, extra: Int, data: Long, pos: Long, pass: String) {
        if (flags and 0x18L != 0L) throw LockedRar()
        val bodyFrom = c.i; val bodyEnd = head.size - extra
        val ff = c.v(); val unp = c.v(); c.v(); val fixed = c.i
        if (ff and 2L != 0L) c.take(4); val crcAt = c.i; val sum = if (ff and 4L != 0L) le32(c.take(4), 0) else 0; val rest = c.i
        val method = (c.v() shr 7).toInt() and 7
        val x = Cur(head.copyOfRange(bodyEnd, head.size)); val keep = ByteArrayOutputStream(); var enc: Cur? = null; var hash: ByteArray? = null
        while (x.i < x.b.size) { val n = x.v().toInt(); val r = x.take(n); val t = Cur(r).v().toInt(); when (t) { 1 -> enc = Cur(r).apply { v() }; 2 -> hash = vint(n.toLong()) + r; else -> { keep.write(vint(n.toLong())); keep.write(r) } } }
        if (enc == null) { sums += null; put(head); put(pos, data, null, null); return }
        if (enc.v() != 0L) throw LockedRar()
        val ef = enc.v(); val log = enc.take(1)[0].toInt() and 0xff; val k = key5(pass, enc.take(16), log); val iv = enc.take(16)
        if (ef and 1L != 0L) verify(k, enc.take(12))
        val mixed = ef and 2L != 0L
        sums += if (mixed && ff and 4L != 0L) Sum(k.sum, sum) else null
        if (!mixed && hash != null) keep.write(hash)
        // Şifreli veri 16'nın katına tamamlanır; sıkıştırılmamış dosyada fazlalık atılmalı.
        val len = if (method == 0 && ff and 8L == 0L) minOf(unp, data) else if (exact || solid) packed(pos, data, k.key, iv) else data
        val body = ByteArrayOutputStream(); val ex = keep.toByteArray()
        body.write(vint(2)); body.write(vint(if (ex.isEmpty()) flags and 1L.inv() else flags)); if (ex.isNotEmpty()) body.write(vint(ex.size.toLong())); if (flags and 2L != 0L) body.write(vint(len))
        // Parolayla karışmış özet libarchive'e verilmez, çıkarırken burada denetlenir.
        val nf = if (mixed) ff and 4L.inv() else ff
        body.write(vint(nf)); body.write(head, skipV(head, bodyFrom), fixed - skipV(head, bodyFrom)); body.write(head, fixed, crcAt - fixed); if (nf and 4L != 0L) body.write(head, crcAt, 4); body.write(head, rest, bodyEnd - rest); body.write(ex)
        val b = body.toByteArray(); val sized = vint(b.size.toLong()) + b
        put(int32(crc(sized, 0)) + sized); put(pos, len, k.key, iv)
    }
    private fun skipV(b: ByteArray, at: Int) = Cur(b, at).apply { v() }.i

    // ---- RAR 3/4
    private val keys4 = HashMap<String, Pair<ByteArray, ByteArray>>()
    private fun key4(pass: String, salt: ByteArray) = keys4.getOrPut(salt.joinToString(",")) {
        val raw = pass.toByteArray(Charsets.UTF_16LE) + salt; val md = MessageDigest.getInstance("SHA-1"); val iv = ByteArray(16); val n = ByteArray(3)
        // 262.144 tur; küçük parçaları biriktirip vermek çok daha hızlıdır.
        val step = raw.size + 3; val block = ByteArray(step * 256)
        for (i in 0 until 0x40000 step 256) {
            for (j in 0 until 256) { val v = i + j; System.arraycopy(raw, 0, block, j * step, raw.size); n[0] = v.toByte(); n[1] = (v shr 8).toByte(); n[2] = (v shr 16).toByte(); System.arraycopy(n, 0, block, j * step + raw.size, 3) }
            if (i % 0x4000 == 0) { md.update(block, 0, step); iv[i / 0x4000] = (md.clone() as MessageDigest).digest()[19]; md.update(block, step, block.size - step) } else md.update(block)
        }
        val d = md.digest(); ByteArray(16) { d[it / 4 * 4 + 3 - it % 4] } to iv
    }
    private fun four(pass: String) {
        put(SIG4); var pos = 7L; var locked = false; val end = f.length()
        while (pos + 7 <= end) {
            var head: ByteArray
            if (locked) {
                if (end - pos < 24) break
                val (k, iv) = key4(pass, at(pos, 8)); val n = le16(aes(k, iv, at(pos + 8, 16)), 5); val whole = (n + 15) / 16 * 16
                if (n < 7 || pos + 8 + whole > end) throw WrongPassword()
                head = aes(k, iv, at(pos + 8, whole)).copyOf(n); pos += 8 + whole
            } else { val n = le16(at(pos, 7), 5); if (n < 7) throw IOException("rar"); head = at(pos, n); pos += n }
            if (crc(head, 2) and 0xffff != le16(head, 0)) throw if (locked) WrongPassword() else IOException("rar crc")
            val type = head[2].toInt() and 0xff; var flags = le16(head, 3)
            var data = if (flags and 0x8000 != 0 && head.size >= 11) le32(head, 7).toLong() and 0xffffffffL else 0L
            when (type) {
                0x73 -> {
                    if (flags and 1 != 0) throw LockedRar()
                    if (flags and 0x80 != 0) { locked = true; flags = flags and 0x80.inv(); head[3] = flags.toByte(); seal(head) }
                    put(head)
                }
                0x74 -> {
                    if (head.size < 32) throw IOException("rar")
                    if (flags and 3 != 0) throw LockedRar()
                    val big = flags and 0x100 != 0; if (big) data = data or (le32(head, 32).toLong() shl 32)
                    if (data < 0 || data > end - pos) throw IOException("rar")
                    sums += null
                    if (flags and 4 == 0) { put(head); put(pos, data, null, null) }
                    else {
                        // Eski RAR 2 şifrelemesi (AES öncesi) desteklenmez.
                        if (head[24].toInt() and 0xff < 29) throw LockedRar()
                        val at = 32 + (if (big) 8 else 0) + le16(head, 26); var s = ByteArray(0)
                        if (flags and 0x400 != 0) { if (at + 8 > head.size) throw IOException("rar"); s = head.copyOfRange(at, at + 8); head = head.copyOf(at) + head.copyOfRange(at + 8, head.size) }
                        val (k, iv) = key4(pass, s)
                        val unp = (le32(head, 11).toLong() and 0xffffffffL) or (if (big) le32(head, 36).toLong() shl 32 else 0L)
                        val len = if (head[25].toInt() == 0x30) minOf(unp, data) else data
                        flags = flags and 0x404.inv(); head[3] = flags.toByte(); head[4] = (flags shr 8).toByte(); head[5] = head.size.toByte(); head[6] = (head.size shr 8).toByte()
                        int32(len.toInt()).copyInto(head, 7); if (big) int32((len ushr 32).toInt()).copyInto(head, 32)
                        seal(head); put(head); put(pos, len, k, iv)
                    }
                }
                0x7b -> { put(head); return }
                else -> if (data > end - pos) throw IOException("rar")
            }
            pos += data
        }
    }
    private fun seal(h: ByteArray) { val c = crc(h, 2); h[0] = c.toByte(); h[1] = (c shr 8).toByte() }

    companion object {
        private val SIG5 = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1a, 7, 1, 0); private val SIG4 = SIG5.copyOf(6) + byteArrayOf(0)
        private const val MAX = 4 shl 20
        private fun crc(b: ByteArray, from: Int) = CRC32().apply { update(b, from, b.size - from) }.value.toInt()
        private fun le16(b: ByteArray, i: Int) = (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8)
        private fun le32(b: ByteArray, i: Int) = le16(b, i) or (le16(b, i + 2) shl 16)
        private fun int32(v: Int) = ByteArray(4) { (v shr (it * 8)).toByte() }
        private fun vint(v: Long): ByteArray { val o = ByteArrayOutputStream(); var x = v; do { val b = (x and 0x7f).toInt(); x = x ushr 7; o.write(if (x != 0L) b or 0x80 else b) } while (x != 0L); return o.toByteArray() }
        private fun aes(key: ByteArray, iv: ByteArray, b: ByteArray): ByteArray = Cipher.getInstance("AES/CBC/NoPadding").run { init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv)); doFinal(b) }

        /** RAR değilse null döner. Parola yanlışsa [WrongPassword]. Yalnız ad listelenecekse [exact] gerekmez, büyük arşiv çabuk açılır. */
        fun open(file: File, password: String, exact: Boolean = true): RarKey? {
            val r = RandomAccessFile(file, "r")
            try {
                val sig = ByteArray(8); r.read(sig)
                val k = RarKey(r, exact)
                if (sig.contentEquals(SIG5)) k.five(password) else if (sig.copyOf(7).contentEquals(SIG4)) k.four(password) else { r.close(); return null }
                return k
            } catch (t: Throwable) { r.close(); throw t }
        }
        /** Açılan veri, parolayla karıştırılmış özetle uyuşuyor mu? */
        fun matches(s: Sum, crc: Int): Boolean {
            val d = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(s.key, "HmacSHA256")) }.doFinal(int32(crc))
            var x = 0; for (i in 0 until 32 step 4) x = x xor le32(d, i); return x == s.want
        }
    }
}
