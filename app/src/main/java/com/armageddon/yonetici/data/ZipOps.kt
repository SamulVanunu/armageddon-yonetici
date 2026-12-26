package com.armageddon.yonetici.data

import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ZipOps {
    fun create(sources: List<File>, target: File, p: Progress) {
        p.total = sources.sumOf { FileOps.sizeOf(it) }
        val tmp = File(target.parentFile, ".${System.nanoTime()}.part")
        try {
            ZipOutputStream(Disk.output(tmp).buffered(1 shl 16)).use { z -> sources.forEach { add(z, it, "", p) } }
            if (!Disk.rename(tmp, target)) throw IOException(target.path)
            p.touched += target.path
        } finally { if (tmp.exists()) Disk.delete(tmp) }
    }

    private fun add(z: ZipOutputStream, f: File, prefix: String, p: Progress) {
        p.check()
        val name = prefix + f.name
        if (f.isDirectory) {
            z.putNextEntry(ZipEntry("$name/").apply { time = f.lastModified() }); z.closeEntry()
            f.listFiles()?.sortedBy { it.name }?.forEach { add(z, it, "$name/", p) }
        } else {
            p.file(f.name)
            z.putNextEntry(ZipEntry(name).apply { time = f.lastModified() })
            f.inputStream().use { i ->
                val b = ByteArray(1 shl 16)
                while (true) { p.check(); val n = i.read(b); if (n < 0) break; z.write(b, 0, n); p.add(n.toLong()) }
            }
            z.closeEntry()
        }
    }
}
