package com.armageddon.yonetici.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import java.util.zip.ZipFile

internal enum class Upgrade { NEW, NEWER, SAME, OLDER, UNKNOWN }
internal fun compareVersions(installed: Long?, incoming: Long): Upgrade = when {
    installed == null -> Upgrade.NEW
    incoming > installed -> Upgrade.NEWER
    incoming == installed -> Upgrade.SAME
    else -> Upgrade.OLDER
}

internal data class ApkPreview(
    val pkg: String, val label: String, val icon: ImageBitmap?,
    val incoming: String, val installed: String?, val upgrade: Upgrade,
    val differentSigner: Boolean,
)

@Suppress("DEPRECATION")
private fun PackageInfo.code() = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()
private fun PackageInfo.version() = versionName?.takeIf { it.isNotBlank() }?.let { "$it (${code()})" } ?: code().toString()

@Suppress("DEPRECATION")
private fun PackageInfo.signers(): Set<android.content.pm.Signature> {
    if (Build.VERSION.SDK_INT < 28) return signatures.orEmpty().toSet()
    val signing = signingInfo ?: return emptySet()
    return signing.apkContentsSigners.orEmpty().toSet()
}

private fun differentSigner(installed: PackageInfo, candidate: PackageInfo): Boolean {
    val old = installed.signers()
    val new = candidate.signers()
    if (old.isEmpty() || new.isEmpty() || old == new) return false
    if (Build.VERSION.SDK_INT >= 28 && old.size == 1 && new.size == 1 &&
        candidate.signingInfo?.signingCertificateHistory?.contains(old.first()) == true) return false
    return true
}

@Suppress("DEPRECATION")
private fun readPackage(context: Context, file: File): ApkPreview? {
    val pm = context.packageManager
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val pkg = pm.getPackageArchiveInfo(file.path, flags) ?: return null
    val app = pkg.applicationInfo ?: return null
    app.sourceDir = file.path
    app.publicSourceDir = file.path
    val old = try { pm.getPackageInfo(pkg.packageName, flags) }
        catch (_: PackageManager.NameNotFoundException) { null }
        catch (_: SecurityException) { return ApkPreview(pkg.packageName, pkg.packageName, null, pkg.version(), null, Upgrade.UNKNOWN, false) }
    val icon = runCatching { app.loadIcon(pm).toBitmap(120, 120).asImageBitmap() }.getOrNull()
    val label = runCatching { app.loadLabel(pm).toString().lineSequence().first().take(96) }.getOrDefault(pkg.packageName)
    return ApkPreview(pkg.packageName, label, icon, pkg.version(), old?.version(),
        compareVersions(old?.code(), pkg.code()), old != null && differentSigner(old, pkg))
}

/** Only inspect the base APK. Android verifies the full set during installation. */
internal fun previewApk(context: Context, file: File): ApkPreview? {
    if (extOf(file.name) == "apk") return readPackage(context, file)
    return ZipFile(file).use { zip ->
        val entries = Backup.installEntries(zip)
        val base = entries.firstOrNull { it.name.substringAfterLast('/') in setOf("base.apk", "base-master.apk") }
            ?: entries.singleOrNull { !it.name.substringAfterLast('/').startsWith("split_") }
            ?: return null
        val limit = 256L * 1024 * 1024
        if (base.size !in 1..limit || context.cacheDir.usableSpace < base.size + 8_388_608) return null
        val temp = File.createTempFile("preview-", ".apk", context.cacheDir)
        try {
            zip.getInputStream(base).use { input ->
                temp.outputStream().use { output ->
                    val buf = ByteArray(65536)
                    var bytes = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        bytes += n
                        if (bytes > base.size) return null
                        output.write(buf, 0, n)
                    }
                    if (bytes != base.size) return null
                }
            }
            readPackage(context, temp)
        } finally { temp.delete() }
    }
}
