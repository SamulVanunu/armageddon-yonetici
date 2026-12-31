package com.armageddon.yonetici

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.MatrixCursor
import android.net.Uri
import android.provider.DocumentsContract as Docs
import com.armageddon.yonetici.data.FolderGrants as Grants
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FolderGrantsTest {
    private val cr get() = RuntimeEnvironment.getApplication().contentResolver
    private fun tree(id: String) = Docs.buildTreeDocumentUri(Grants.AUTHORITY, id)

    @Test fun sameVolumeAndSubtreeOnly() {
        val uri = tree("primary:Android/data/com.example")
        assertEquals("Android/data/com.example", Grants.match(uri, "primary", "Android/data")?.name)
        assertEquals("primary:Android/data/com.example/files",
            Docs.getDocumentId(Grants.match(uri, "primary", "Android/data/com.example/files")!!.uri))
        assertNull(Grants.match(uri, "primary", "Android/data/com.example2"))
        assertNull(Grants.match(uri, "1234-5678", "Android/data"))
        assertNull(Grants.match(uri, "primary", "Android/obb"))
        assertNull(Grants.match(uri.buildUpon().authority("other").build(), "primary", "Android/data"))
        for (path in listOf("Android/data2", "Android/data/../obb", "Android/data//x", "Android", "Download")) {
            assertNull(Grants.match(tree("primary:$path"), "primary", "Android/data"))
        }
    }

    @Test fun remembersOnlyReadAndHonorsRevocation() {
        val tree = tree("1234-5678:Android/obb/com.example")
        assertNull(Grants.rememberRead(cr, tree, "primary", "Android/obb"))
        assertTrue(cr.persistedUriPermissions.none { it.uri == tree })
        val selected = Grants.rememberRead(cr, tree, "1234-5678", "Android/obb")
        assertNotNull(selected)
        assertEquals(selected, Grants.saved(cr, "1234-5678", "Android/obb").single())
        assertFalse(cr.persistedUriPermissions.single { it.uri == tree }.isWritePermission)
        cr.releasePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        assertTrue(Grants.saved(cr, "1234-5678", "Android/obb").isEmpty())
    }

    @Test fun onlyRealChildrenAreListedAndHiddenSettingIsRespected() {
        val id = "primary:Android/data/com.example"
        val tree = tree(id)
        val folder = Grants.match(tree, "primary", "Android/data")!!
        val provider = object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri): String? = null
            override fun insert(uri: Uri, values: ContentValues?): Uri? = error("read only")
            override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = error("read only")
            override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = error("read only")
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                args: Array<out String>?, sort: String?): MatrixCursor {
                assertEquals(Docs.buildChildDocumentsUriUsingTree(tree, id), uri)
                return MatrixCursor(projection!!).apply {
                    addRow(arrayOf("$id/a", "a", "text/plain"))
                    addRow(arrayOf("$id/a", "a", "text/plain"))
                    addRow(arrayOf("$id/files", "files", Docs.Document.MIME_TYPE_DIR))
                    addRow(arrayOf("$id/.secret", ".secret", "text/plain"))
                    addRow(arrayOf("$id/..", "..", Docs.Document.MIME_TYPE_DIR))
                    addRow(arrayOf("primary:Download/sample", "sample", "text/plain"))
                }
            }
        }
        provider.attachInfo(RuntimeEnvironment.getApplication(), android.content.pm.ProviderInfo().apply {
            authority = Grants.AUTHORITY
        })
        ShadowContentResolver.registerProviderInternal(Grants.AUTHORITY, provider)
        val items = Grants.children(cr, folder, false)
        assertEquals(listOf("files", "a"), items.map { it.name })
        assertTrue(items.first().directory)
        assertEquals("$id/a", Docs.getDocumentId(items.last().uri))
        assertEquals(3, Grants.children(cr, folder, true).size)
    }
}
