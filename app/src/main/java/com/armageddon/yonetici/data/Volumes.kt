package com.armageddon.yonetici.data

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import java.io.File

enum class VolumeType { INTERNAL, SD, USB }
data class Volume(val type: VolumeType, val label: String, val root: String, val total: Long, val free: Long) {
    val used get() = (total - free).coerceAtLeast(0)
    val fraction get() = if (total > 0) used.toFloat() / total else 0f
}

object Volumes {
    fun list(c: Context): List<Volume> {
        val sm = c.getSystemService(StorageManager::class.java)
        return sm.storageVolumes.mapNotNull { v ->
            if (v.state != Environment.MEDIA_MOUNTED && v.state != Environment.MEDIA_MOUNTED_READ_ONLY) return@mapNotNull null
            val dir: File = when {
                v.isPrimary -> Environment.getExternalStorageDirectory()
                Build.VERSION.SDK_INT >= 30 -> v.directory ?: v.uuid?.let { File("/storage/$it") }
                // TV kutularında USB yolu her zaman /storage/<kimlik> olmaz; sistemin bildiği yolu sor.
                else -> runCatching { File(v.javaClass.getMethod("getPath").invoke(v) as String) }.getOrNull() ?: v.uuid?.let { File("/storage/$it") }
            } ?: return@mapNotNull null
            if (!v.isPrimary && !dir.canRead()) return@mapNotNull null
            val desc = v.getDescription(c) ?: dir.name
            val type = when {
                v.isPrimary -> VolumeType.INTERNAL
                desc.contains("usb", true) || desc.contains("otg", true) -> VolumeType.USB
                else -> VolumeType.SD
            }
            val total = dir.totalSpace
            if (v.isPrimary) internal(c, desc, dir)
            else Volume(type, desc, dir.path, total, dir.usableSpace)
        }
    }

    /**
     * Telefonun Ayarlar ekranıyla aynı kaynağı kullanır. usableSpace, Android'in gerektiğinde kendiliğinden
     * temizlediği önbelleği dolu sayar ve boş alanı olduğundan az gösterir.
     */
    private fun internal(c: Context, desc: String, dir: File): Volume {
        val stats = if (Build.VERSION.SDK_INT < 26) null else runCatching {
            val m = c.getSystemService(StorageStatsManager::class.java)
            m.getTotalBytes(StorageManager.UUID_DEFAULT) to m.getFreeBytes(StorageManager.UUID_DEFAULT)
        }.getOrNull()?.takeIf { (total, free) -> total > 0 && free in 0..total }
        val (total, free) = stats ?: (advertised(dir.totalSpace) to dir.usableSpace)
        return Volume(VolumeType.INTERNAL, desc, dir.path, total, free)
    }

    /** 113 GB'lık veri bölümünü telefonun kutusunda yazan 128 GB'a yuvarlar. */
    fun advertised(bytes: Long): Long {
        var size = 1_000_000_000L
        while (size < bytes) size *= 2
        // 1 TB ve üstü modeller 1000 GB olarak satılır.
        return when (size) { 1_024_000_000_000L -> 1_000_000_000_000L.let { if (it >= bytes) it else size }; else -> size }
    }
}
