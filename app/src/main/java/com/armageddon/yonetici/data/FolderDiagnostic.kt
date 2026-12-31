package com.armageddon.yonetici.data

import android.content.Context
import android.os.Build
import android.os.Environment
import java.io.File
import java.nio.file.Files

/** Read-only local diagnosis. No names, file bytes, grants or remote requests are collected. */
internal object FolderDiagnostic {
    internal fun directStatus(file: File): String = try {
        when (val entries = file.list()) {
            null -> "unavailable"
            else -> if (entries.isEmpty()) "empty" else "visible"
        }
    } catch (_: SecurityException) { "denied" }
    internal fun streamStatus(file: File): String = try {
        Files.newDirectoryStream(file.toPath()).use {
            if (it.iterator().hasNext()) "visible" else "empty"
        }
    } catch (_: java.nio.file.AccessDeniedException) { "denied" }
      catch (_: java.nio.file.NoSuchFileException) { "missing" }
      catch (_: SecurityException) { "denied" }
      catch (e: Exception) { e.javaClass.simpleName }

    fun check(context: Context, path: String): String {
        val file = File(path)
        val allFiles = if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager() else null
        val installer = if (Build.VERSION.SDK_INT >= 26) runCatching {
            context.packageManager.canRequestPackageInstalls()
        }.getOrNull() else null
        val stream = if (Build.VERSION.SDK_INT >= 26) streamStatus(file) else "not supported"
        return listOf(
            "Android API: ${Build.VERSION.SDK_INT}",
            "Security patch: ${Build.VERSION.SECURITY_PATCH}",
            "All files: $allFiles",
            "APK installer: $installer",
            "File.list: ${directStatus(file)}",
            "Directory stream: $stream"
        ).joinToString("\n")
    }
}
