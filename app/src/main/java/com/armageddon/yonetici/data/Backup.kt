package com.armageddon.yonetici.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import com.armageddon.yonetici.App
import com.armageddon.yonetici.R
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Yedeklenen dosyanın kime ait olduğu. */
data class BackupInfo(val pkg: String, val code: Long)
class NotInstallable : IOException("no apk")

/**
 * Uygulama yedeği. Tek parçalı uygulama .apk, Play Store'un böldüğü uygulama bütün parçalarıyla tek .apks olur.
 * Yalnız kurulum dosyaları yedeklenir; uygulamaların içindeki verilere Android izin vermez.
 */
object Backup {
    private const val META = "armageddon.json"
    val bundleExt = setOf("apks", "xapk", "apkm")

    fun fileName(a: AppInfo): String {
        val safe = a.label.replace(Regex("[\\\\/:*?\"<>|\u0000-\u001f]"), " ").replace(Regex("\\s+"), " ").trim().trimStart('.').ifEmpty { a.pkg }
        val v = a.version.replace(Regex("[\\\\/:*?\"<>|\\s]+"), " ").trim()
        return (if (v.isEmpty()) safe else "$safe $v").take(110) + if (a.splits.isEmpty()) ".apk" else ".apks"
    }
    private fun parts(a: AppInfo) = listOf("base.apk" to File(a.apkPath)) + a.splits.map { File(it).name to File(it) }

    /** Bu sürümün sağlam yedeği zaten var mı: adı ve parçalarının boyu aynı olmalı. */
    private fun same(f: File, a: AppInfo): Boolean = f.isFile && if (a.splits.isEmpty()) f.length() == File(a.apkPath).length() else runCatching {
        ZipFile(f).use { z -> parts(a).all { (n, p) -> z.getEntry(n)?.size == p.length() } }
    }.getOrDefault(false)

    /** Yeni dosyayı döndürür; aynısı zaten yedekliyse null. */
    fun save(a: AppInfo, dir: File, p: Progress): File? {
        p.check(); p.file(a.label)
        val want = File(dir, fileName(a))
        if (same(want, a)) { p.add(a.apkSize); return null }
        if (!Disk.mkdirs(dir)) throw IOException(dir.path)
        FileOps.ensureSpace(dir, a.apkSize)
        val out = FileOps.freeName(dir, want.name)
        if (a.splits.isEmpty()) { FileOps.copyFile(File(a.apkPath), out, p, a.label); return out }
        val tmp = File(dir, ".${System.nanoTime()}.part")
        try {
            val o = Disk.output(tmp)
            ZipOutputStream(o.buffered(1 shl 16)).use { z ->
                fun put(n: String, size: Long, crc: Long, w: () -> Unit) { z.putNextEntry(ZipEntry(n).apply { method = ZipEntry.STORED; this.size = size; compressedSize = size; this.crc = crc }); w(); z.closeEntry() }
                val m = JSONObject().put("pkg", a.pkg).put("code", a.code).put("version", a.version).put("label", a.label).toString().toByteArray()
                put(META, m.size.toLong(), CRC32().apply { update(m) }.value) { z.write(m) }
                val b = ByteArray(1 shl 18)
                for ((n, f) in parts(a)) {
                    val crc = CRC32(); f.inputStream().use { i -> while (true) { p.check(); val k = i.read(b); if (k < 0) break; crc.update(b, 0, k) } }
                    put(n, f.length(), crc.value) { f.inputStream().use { i -> while (true) { p.check(); val k = i.read(b); if (k < 0) break; z.write(b, 0, k); p.add(k.toLong()) } } }
                }
                z.finish(); z.flush(); Disk.sync(o)
            }
            p.check()
            if (!Disk.rename(tmp, out)) throw IOException(out.path)
            p.touched += out.path
            return out
        } finally { if (tmp.exists()) Disk.delete(tmp) }
    }

    fun infoOf(c: Context, f: File): BackupInfo? = runCatching {
        if (extOf(f.name) == "apks") ZipFile(f).use { z -> JSONObject(z.getInputStream(z.getEntry(META)).use { it.readBytes() }.decodeToString()).let { BackupInfo(it.getString("pkg"), it.getLong("code")) } }
        else c.packageManager.getPackageArchiveInfo(f.path, 0)?.let { BackupInfo(it.packageName, @Suppress("DEPRECATION") if (Build.VERSION.SDK_INT >= 28) it.longVersionCode else it.versionCode.toLong()) }
    }.getOrNull()

    /** "Yalnız son sürüm kalsın" açıkken: aynı uygulamanın daha eski yedeklerini siler. Başka hiçbir dosyaya dokunmaz. */
    fun dropOlder(a: AppInfo, dir: File, keep: File, p: Progress, info: (File) -> BackupInfo?) {
        val head = fileName(a).substringBeforeLast('.').removeSuffix(a.version.trim()).trim()
        dir.listFiles().orEmpty().filter { it.isFile && it != keep && it.name.startsWith(head) && extOf(it.name) in setOf("apk", "apks") }.forEach { f ->
            p.check()
            val i = info(f) ?: return@forEach
            p.check()
            if (i.pkg == a.pkg && i.code < a.code && Disk.delete(f)) p.touched += f.path
        }
    }

    internal fun installEntries(z: ZipFile): List<ZipEntry> {
        val l = z.entries().asSequence().filter { !it.isDirectory && it.name.endsWith(".apk", true) && !it.name.contains("..") }.toList()
        // bundletool çıktısında parçalar splits/ altındadır; ayrıca duran tek parçalı kopyalar karışmasın.
        return l.filter { !it.name.contains('/') }.ifEmpty { l.filter { it.name.startsWith("splits/") } }.ifEmpty { throw NotInstallable() }
    }

    /** .apks, .xapk ve .apkm içindeki bütün parçaları tek oturumda kurar. Son onayı her zaman Android sorar. */
    fun install(c: Context, f: File, p: Progress) {
        val pi = c.packageManager.packageInstaller
        ZipFile(f).use { z ->
            val use = installEntries(z)
            p.total = use.sumOf { it.size.coerceAtLeast(0) }; p.file(f.name)
            val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setSize(p.total) })
            try {
                pi.openSession(id).use { s ->
                    val b = ByteArray(1 shl 18)
                    use.forEachIndexed { i, e -> z.getInputStream(e).use { x -> s.openWrite("$i.apk", 0, e.size).use { o -> while (true) { p.check(); val k = x.read(b); if (k < 0) break; o.write(b, 0, k); p.add(k.toLong()) }; s.fsync(o) } } }
                    val back = PendingIntent.getBroadcast(c, id, Intent(c, InstallResult::class.java).putExtra("ad", f.name), PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    s.commit(back.intentSender)
                }
            } catch (t: Throwable) { runCatching { pi.abandonSession(id) }; throw t }
        }
    }
}

/** Android'in kurulum sonucu: önce onay penceresi, sonra başarı ya da neden olmadığı. */
class InstallResult : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val app = c.applicationContext as? App ?: return; val l = app.loc
        // İzin ilk kez verildiğinde Android uygulamayı kapatır; pencere yoksa sonuç sistem yazısıyla söylenir.
        fun say(t: String) { if (app.front) app.ops.say(t) else Toast.makeText(app, t, Toast.LENGTH_LONG).show() }
        when (val st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                runCatching { app.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { say(l.getString(R.string.no_app)) }
            }
            PackageInstaller.STATUS_SUCCESS -> { say(l.getString(R.string.install_done)); app.ops.version.value++ }
            PackageInstaller.STATUS_FAILURE_ABORTED -> say(l.getString(R.string.cancelled))
            else -> say(l.getString(when (st) {
                PackageInstaller.STATUS_FAILURE_CONFLICT -> R.string.install_conflict
                PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> R.string.install_incompatible
                PackageInstaller.STATUS_FAILURE_STORAGE -> R.string.err_space
                else -> R.string.install_failed
            }))
        }
    }
}
