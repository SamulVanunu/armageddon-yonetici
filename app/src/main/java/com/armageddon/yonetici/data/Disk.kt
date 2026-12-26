package com.armageddon.yonetici.data

import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/** Android 7-10'da USB ve SD karta yazmak için kullanıcının o diski bir kez seçmesi gerekir. */
class NeedUsbAccess(val root: String) : IOException("usb access")

interface DiskBridge {
    fun handles(f: File): Boolean
    fun mkdir(f: File): Boolean
    fun create(f: File): OutputStream
    fun delete(f: File): Boolean
    fun move(from: File, to: File): Boolean
}

/** Bütün yazma işlemleri buradan geçer. Doğrudan yazılamayan diskler köprü üzerinden yazılır. */
object Disk {
    @Volatile var bridge: DiskBridge? = null
    private fun via(f: File) = bridge?.takeIf { it.handles(f) }

    fun mkdirs(f: File): Boolean {
        if (f.isDirectory) return true
        val b = via(f) ?: return f.mkdirs() || f.isDirectory
        val parent = f.parentFile ?: return false
        return mkdirs(parent) && (b.mkdir(f) || f.isDirectory)
    }
    fun output(f: File): OutputStream = via(f)?.create(f) ?: FileOutputStream(f)
    fun sync(o: OutputStream) { (o as? FileOutputStream)?.let { it.flush(); runCatching { it.fd.sync() } } }
    fun delete(f: File): Boolean = via(f)?.delete(f) ?: f.delete()
    fun deleteAll(f: File): Boolean = via(f)?.let { !f.exists() || it.delete(f) } ?: f.deleteRecursively()
    fun rename(from: File, to: File): Boolean {
        val a = via(from); val b = via(to)
        return if (a == null && b == null) from.renameTo(to) else if (a != null && b != null) a.move(from, to) else false
    }
}

class SafBridge(private val c: Context) : DiskBridge {
    /** Yazılamadığı görülen disk kökleri. */
    @Volatile var roots: List<String> = emptyList()
    private val cr get() = c.contentResolver

    /** Kısıtlama Android 11'de kalktı. Bazı kutular eski sürümde de doğrudan yazmaya izin verir, bu yüzden denenir. */
    fun detect(removable: List<String>) {
        roots = if (Build.VERSION.SDK_INT >= 30) emptyList() else removable.filter { r ->
            val probe = File(r, ".yazma_${System.nanoTime()}")
            !runCatching { probe.createNewFile().also { probe.delete() } }.getOrDefault(false)
        }
    }

    private fun rootOf(f: File) = roots.filter { f.path == it || f.path.startsWith("$it/") }.maxByOrNull { it.length }
    override fun handles(f: File) = rootOf(f) != null

    private fun volumeId(root: String) = File(root).name
    private fun tree(root: String): Uri = cr.persistedUriPermissions.firstOrNull {
        it.isWritePermission && runCatching { DocumentsContract.getTreeDocumentId(it.uri) == volumeId(root) + ":" }.getOrDefault(false)
    }?.uri ?: throw NeedUsbAccess(root)

    private fun doc(f: File): Uri {
        val r = rootOf(f) ?: throw IOException(f.path)
        return DocumentsContract.buildDocumentUriUsingTree(tree(r), volumeId(r) + ":" + f.path.removePrefix(r).trim('/'))
    }

    override fun mkdir(f: File) = DocumentsContract.createDocument(cr, doc(f.parentFile!!), DocumentsContract.Document.MIME_TYPE_DIR, f.name) != null
    override fun create(f: File): OutputStream {
        if (f.exists()) DocumentsContract.deleteDocument(cr, doc(f))
        val u = DocumentsContract.createDocument(cr, doc(f.parentFile!!), "application/octet-stream", f.name) ?: throw IOException(f.path)
        return cr.openOutputStream(u) ?: throw IOException(f.path)
    }
    override fun delete(f: File) = DocumentsContract.deleteDocument(cr, doc(f))
    override fun move(from: File, to: File): Boolean {
        if (rootOf(from) != rootOf(to)) return false
        val src = doc(from)
        if (from.parent == to.parent) return DocumentsContract.renameDocument(cr, src, to.name) != null || to.exists()
        val moved = runCatching { DocumentsContract.moveDocument(cr, src, doc(from.parentFile!!), doc(to.parentFile!!)) }.getOrNull() ?: return false
        if (from.name != to.name) DocumentsContract.renameDocument(cr, moved, to.name)
        return to.exists()
    }

    fun accept(tree: Uri, root: String): Boolean {
        val ok = runCatching { DocumentsContract.getTreeDocumentId(tree) == volumeId(root) + ":" }.getOrDefault(false)
        if (ok) cr.takePersistableUriPermission(tree, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        return ok
    }
}
