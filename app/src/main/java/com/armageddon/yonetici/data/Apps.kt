package com.armageddon.yonetici.data

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import android.os.storage.StorageManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.util.Locale

/**
 * Telefonda yüklü bir uygulama. [apkSize] kurulum dosyalarının (bölünmüş APK'lar dahil) boyutudur ve her zaman bilinir.
 * [used] uygulama + veri + önbelleğin toplamıdır; yalnız kullanım erişimi verilince okunur, yoksa -1.
 */
data class AppInfo(
    val pkg: String,
    val label: String,
    val version: String,
    val apkPath: String,
    val splits: List<String>,
    val apkSize: Long,
    val system: Boolean,
    val launchable: Boolean,
    val updated: Long,
    val code: Long = 0,
)

object Apps {
    /** Yüklü uygulamalar. Boyutları hızlıdır (dosya boyu); kurulum boyutu satırda ayrıca okunur. */
    fun list(c: Context): List<AppInfo> {
        val pm = c.packageManager
        val pkgs = runCatching {
            if (Build.VERSION.SDK_INT >= 33) pm.getInstalledPackages(PackageManager.PackageInfoFlags.of(0))
            else @Suppress("DEPRECATION") pm.getInstalledPackages(0)
        }.getOrDefault(emptyList())
        val mine = c.packageName
        return pkgs.mapNotNull { p ->
            val ai = p.applicationInfo ?: return@mapNotNull null
            if (p.packageName == mine) return@mapNotNull null
            val splits = ai.splitSourceDirs?.toList().orEmpty()
            val size = runCatching { File(ai.sourceDir).length() }.getOrDefault(0L) + splits.sumOf { runCatching { File(it).length() }.getOrDefault(0L) }
            AppInfo(
                p.packageName,
                runCatching { ai.loadLabel(pm).toString() }.getOrDefault(p.packageName).ifBlank { p.packageName },
                p.versionName.orEmpty(),
                ai.sourceDir,
                splits,
                size,
                ai.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                runCatching { pm.getLaunchIntentForPackage(p.packageName) != null }.getOrDefault(false),
                p.lastUpdateTime,
                @Suppress("DEPRECATION") if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else p.versionCode.toLong(),
            )
        }.sortedBy { foldText(it.label) }
    }

    /** Boyutları okumak için gereken "kullanım erişimi" izni var mı. */
    fun hasUsageAccess(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        val op = c.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = runCatching {
            if (Build.VERSION.SDK_INT >= 29) op.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
            else @Suppress("DEPRECATION") op.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        }.getOrDefault(AppOpsManager.MODE_ERRORED)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Uygulama + veri boyutu; izin yoksa ya da okunamazsa -1. */
    fun installedSize(c: Context, pkg: String): Long {
        if (Build.VERSION.SDK_INT < 26) return -1
        return runCatching {
            val ssm = c.getSystemService(StorageStatsManager::class.java)
            val ai = c.packageManager.getApplicationInfo(pkg, 0)
            val uuid = ai.storageUuid
            val s = ssm.queryStatsForPackage(uuid, pkg, Process.myUserHandle())
            s.appBytes + s.dataBytes + s.cacheBytes
        }.getOrDefault(-1)
    }

    private val icons = java.util.concurrent.ConcurrentHashMap<String, ImageBitmap>()
    fun icon(c: Context, pkg: String): ImageBitmap? {
        icons[pkg]?.let { return it }
        return runCatching {
            val b = toBitmap(c.packageManager.getApplicationIcon(pkg)).asImageBitmap()
            icons[pkg] = b
            b
        }.getOrNull()
    }
    private fun toBitmap(d: Drawable, px: Int = 144): Bitmap {
        (d as? BitmapDrawable)?.bitmap?.let { return it }
        val b = Bitmap.createBitmap(d.intrinsicWidth.coerceIn(1, px).let { if (it < 2) px else px }, px, Bitmap.Config.ARGB_8888)
        Canvas(b).let { d.setBounds(0, 0, it.width, it.height); d.draw(it) }
        return b
    }
}
