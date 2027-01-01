package com.armageddon.yonetici.data

import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale

object FileChecksum {
    fun sha256(file: File, check: () -> Unit = {}): String {
        val before = FileIdentity.read(file)
        require(!before.directory)
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val bytes = ByteArray(128 * 1024)
            while (true) {
                check()
                val n = input.read(bytes)
                if (n < 0) break
                digest.update(bytes, 0, n)
            }
        }
        check()
        if (FileIdentity.read(file) != before) throw IOException("file changed during checksum")
        return digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 255) }
    }

    fun normalise(value: String): String? = value.trim().lowercase(Locale.ROOT).takeIf {
        it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' }
    }
}
