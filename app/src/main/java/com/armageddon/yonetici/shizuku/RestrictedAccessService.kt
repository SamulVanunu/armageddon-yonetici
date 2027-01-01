package com.armageddon.yonetici.shizuku

import android.content.Context
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.Process
import androidx.annotation.Keep
import java.io.File

/** No general shell, network, private app storage or write capability. */
@Keep
class RestrictedAccessService @Keep constructor(context: Context) : IRestrictedAccess.Stub() {
    private val owner = context.applicationInfo.uid
    private val storage = File("/storage/emulated/${owner / 100000}")

    private fun authorize() {
        if (Binder.getCallingUid() != owner) throw SecurityException("Wrong caller")
    }

    override fun list(relative: String): Array<String> {
        authorize()
        val folder = SharedPaths.resolve(storage, relative)
        val entries = folder.listFiles() ?: throw IllegalStateException("Folder unavailable")
        // Keep one Binder reply well below the transaction limit. Never pretend a truncated list is complete.
        if (entries.size > 1000) throw IllegalStateException("Directory exceeds preview limit")
        val result = entries.mapNotNull { file ->
            val checked = runCatching { SharedPaths.resolve(storage, "$relative/${file.name}") }.getOrNull()
                ?: return@mapNotNull null
            when {
                checked.isDirectory -> "D${file.name}"
                checked.isFile -> "F${file.name}"
                else -> null
            }
        }
        if (result.sumOf { it.length } > 120000) throw IllegalStateException("Directory exceeds preview limit")
        return result.sortedWith(compareBy<String> { it.first() }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.drop(1) }).toTypedArray()
    }

    override fun openRead(relative: String): ParcelFileDescriptor {
        authorize()
        val file = SharedPaths.resolve(storage, relative)
        if (!file.isFile) throw IllegalArgumentException("Not a regular file")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun destroy() {
        val caller = Binder.getCallingUid()
        if (caller != owner && caller != Process.myUid()) throw SecurityException("Wrong caller")
        kotlin.system.exitProcess(0)
    }
}
