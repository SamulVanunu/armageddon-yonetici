package com.armageddon.yonetici.data

/** 53 bayta kadar metin için karekod (sürüm 3, L düzeyi, 29×29). Dolu kareler true. */
object Qr {
    private const val N = 29
    fun make(text: String): Array<BooleanArray> {
        val b = text.toByteArray(); require(b.size <= 53)
        // Veri: bayt kipi, uzunluk, içerik, dolgu
        val bits = ArrayList<Int>(); fun put(v: Int, n: Int) { for (i in n - 1 downTo 0) bits += v shr i and 1 }
        put(4, 4); put(b.size, 8); b.forEach { put(it.toInt() and 255, 8) }; repeat(minOf(4, 440 - bits.size)) { bits += 0 }; while (bits.size % 8 != 0) bits += 0
        val data = bits.chunked(8).map { it.fold(0) { a, x -> a * 2 + x } }.toMutableList(); var pad = 0xEC; while (data.size < 55) { data += pad; pad = pad xor 0xFD }
        val all = data + ecc(data, 15)
        val m = Array(N) { BooleanArray(N) }; val used = Array(N) { BooleanArray(N) }
        fun set(r: Int, c: Int, v: Boolean) { if (r in 0 until N && c in 0 until N) { m[r][c] = v; used[r][c] = true } }
        fun finder(r: Int, c: Int) { for (y in -1..7) for (x in -1..7) set(r + y, c + x, y in 0..6 && x in 0..6 && (y == 0 || y == 6 || x == 0 || x == 6 || (y in 2..4 && x in 2..4))) }
        finder(0, 0); finder(0, N - 7); finder(N - 7, 0)
        for (y in -2..2) for (x in -2..2) set(22 + y, 22 + x, maxOf(kotlin.math.abs(y), kotlin.math.abs(x)) != 1)
        for (i in 8 until N - 8) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
        set(N - 8, 8, true)
        // Biçim bilgisi: L düzeyi, 0 numaralı maske
        val f = 0b111011111000100
        for (i in 0..14) {
            val v = f shr i and 1 == 1
            when { i < 6 -> set(i, 8, v); i < 8 -> set(i + 1, 8, v); else -> set(N - 15 + i, 8, v) }
            when { i < 8 -> set(8, N - 1 - i, v); i == 8 -> set(8, 7, v); else -> set(8, 14 - i, v) }
        }
        var k = 0; var c = N - 1; var up = true
        while (c > 0) {
            if (c == 6) c--
            for (s in 0 until N) { val r = if (up) N - 1 - s else s; for (x in 0..1) if (!used[r][c - x]) { val v = k < all.size * 8 && (all[k / 8] shr (7 - k % 8) and 1) == 1; k++; m[r][c - x] = v != ((r + c - x) % 2 == 0) } }
            up = !up; c -= 2
        }
        return m
    }
    private fun ecc(d: List<Int>, n: Int): List<Int> {
        val exp = IntArray(512); val log = IntArray(256); var x = 1
        for (i in 0 until 255) { exp[i] = x; log[x] = i; x = x shl 1; if (x > 255) x = x xor 0x11D }
        for (i in 255 until 512) exp[i] = exp[i - 255]
        fun mul(a: Int, b: Int) = if (a == 0 || b == 0) 0 else exp[log[a] + log[b]]
        var g = listOf(1); for (i in 0 until n) { val p = IntArray(g.size + 1); g.forEachIndexed { j, v -> p[j] = p[j] xor v; p[j + 1] = p[j + 1] xor mul(v, exp[i]) }; g = p.toList() }
        val r = (d + List(n) { 0 }).toIntArray()
        for (i in d.indices) { val q = r[i]; if (q != 0) g.forEachIndexed { j, v -> r[i + j] = r[i + j] xor mul(v, q) } }
        return r.takeLast(n)
    }
}
