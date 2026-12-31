package com.armageddon.yonetici.data

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract as Docs
import java.io.IOException

/** Only local folders explicitly shared with this app, on the requested volume. */
internal object FolderGrants {
    const val AUTHORITY = "com.android.externalstorage.documents"
    data class Entry(val uri: Uri, val name: String, val directory: Boolean)
    private val roots = listOf("Android/data", "Android/obb")
    fun restricted(path: String) = roots.any { path == it || path.startsWith("$it/") }
    fun atRoot(path: String) = path in roots

    private fun valid(path: String) = restricted(path) && path.split('/').none {
        it.isBlank() || it == "." || it == ".." || '\u0000' in it
    }

    fun match(tree: Uri, volume: String, relative: String): Entry? {
        if (tree.scheme != "content" || tree.authority != AUTHORITY ||
            tree.pathSegments.size != 2 || tree.pathSegments.first() != "tree" ||
            !valid(relative) || volume.isBlank() || ':' in volume || '/' in volume) return null
        val id = Docs.getTreeDocumentId(tree)
        if (!id.startsWith("$volume:")) return null
        val path = id.substringAfter(':')
        if (!valid(path)) return null
        val start = when {
            path == relative || path.startsWith("$relative/") -> path
            relative.startsWith("$path/") -> relative
            else -> return null
        }
        return Entry(Docs.buildDocumentUriUsingTree(tree, "$volume:$start"), start, true)
    }

    fun saved(cr: ContentResolver, volume: String, relative: String): List<Entry> =
        cr.persistedUriPermissions.filter { it.isReadPermission }
            .mapNotNull { match(it.uri, volume, relative) }
            .distinctBy { it.name }.sortedBy { it.name }

    /** A provider can revoke access even if a grant still appears in the system list. */
    fun rememberRead(cr: ContentResolver, tree: Uri, volume: String, relative: String): Entry? {
        val folder = match(tree, volume, relative) ?: return null
        cr.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return folder
    }

    fun children(cr: ContentResolver, folder: Entry, showHidden: Boolean): List<Entry> {
        require(folder.directory && folder.uri.authority == AUTHORITY)
        val id = Docs.getDocumentId(folder.uri)
        val uri = Docs.buildChildDocumentsUriUsingTree(folder.uri, id)
        val fields = arrayOf(Docs.Document.COLUMN_DOCUMENT_ID, Docs.Document.COLUMN_DISPLAY_NAME,
            Docs.Document.COLUMN_MIME_TYPE)
        val result = mutableListOf<Entry>()
        cr.query(uri, fields, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val child = cursor.getString(0) ?: continue
                val name = cursor.getString(1) ?: continue
                if (name.isBlank() || name == "." || name == ".." || '/' in name ||
                    child != "$id/$name" || (!showHidden && name.startsWith('.'))) continue
                result.add(Entry(Docs.buildDocumentUriUsingTree(folder.uri, child), name,
                    cursor.getString(2) == Docs.Document.MIME_TYPE_DIR))
            }
        } ?: throw IOException("Folder unavailable")
        return result.distinctBy { it.uri }.sortedWith(
            compareByDescending<Entry> { it.directory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }
}
