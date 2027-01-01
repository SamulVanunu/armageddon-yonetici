package com.armageddon.yonetici.shizuku

import java.io.File
import java.io.IOException

/** The helper is deliberately limited to shared Android/data and Android/obb of the caller's profile. */
internal object SharedPaths {
    fun valid(relative: String): Boolean =
        (relative == "Android/data" || relative.startsWith("Android/data/") ||
            relative == "Android/obb" || relative.startsWith("Android/obb/")) &&
            relative.split('/').all { it.isNotEmpty() && it != "." && it != ".." && '\u0000' !in it }

    fun resolve(storage: File, relative: String): File {
        require(valid(relative)) { "Invalid shared folder" }
        var current = storage.canonicalFile
        for (part in relative.split('/')) {
            val next = File(current, part)
            if (next.canonicalFile != next) throw IOException("Symbolic link is not supported")
            current = next
        }
        return current
    }
}
