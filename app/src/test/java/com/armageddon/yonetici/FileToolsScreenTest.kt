package com.armageddon.yonetici

import android.os.Environment
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.ui.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "tr-w960dp-h540dp-land-xhdpi", application = App::class)
class FileToolsScreenTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as App
    private lateinit var root: File
    private lateinit var vm: Vm

    @Before fun setup() {
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.AppOpsManager::class.java)).setMode("android:manage_external_storage", android.os.Process.myUid(), app.packageName, android.app.AppOpsManager.MODE_ALLOWED)
        org.robolectric.shadows.ShadowEnvironment.addExternalDir("ext")
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.os.storage.StorageManager::class.java)).addStorageVolume(org.robolectric.shadows.StorageVolumeBuilder("0", Environment.getExternalStorageDirectory(), "Dahili", android.os.Process.myUserHandle(), Environment.MEDIA_MOUNTED).setIsPrimary(true).build())
        org.robolectric.Shadows.shadowOf(app.packageManager).setPackagesForUid(android.os.Process.myUid(), app.packageName)
        root = Environment.getExternalStorageDirectory()
        root.mkdirs()
        vm = Vm(app)
    }

    private fun until(condition: () -> Boolean) = rule.waitUntil(12000) {
        org.robolectric.shadows.ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
        condition()
    }

    @Test fun batchPreviewDoesNotTouchFilesUntilSave() {
        val folder = File(root, "batch-test").apply { mkdirs() }
        val a = File(folder, "a.txt").apply { writeText("A") }
        val b = File(folder, "b.txt").apply { writeText("B") }
        var closed = false
        val items = listOf(FileItem.from(a), FileItem.from(b))
        rule.setContent { ArmageddonTheme(true) { BatchRenameScreen(vm, items) { closed = true } } }
        until { rule.onAllNodesWithText("File-001.txt").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(a.exists()); assertTrue(b.exists())
        rule.onNodeWithText("Kaydet").performClick()
        until { File(folder, "File-002.txt").exists() }
        assertTrue(closed)
        assertEquals("A", File(folder, "File-001.txt").readText())
        assertEquals("B", File(folder, "File-002.txt").readText())
        assertFalse(a.exists()); assertFalse(b.exists())
    }

    @Test fun dualPaneSelectsLocalFileAndCopiesToOtherPane() {
        val folder = File(root, "dual-test").apply { mkdirs() }
        val source = File(folder, "pane-sample.txt").apply { writeText("fixture") }
        val target = File(root, source.name)
        assertFalse(target.exists())
        rule.setContent { ArmageddonTheme(true) { DualPaneScreen(vm, folder.path) } }
        until { rule.onAllNodesWithText(source.name).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("pane-sample.txt seç").performClick()
        rule.onAllNodesWithText("Diğerine kopyala")[0].performClick()
        until { target.exists() && target.length() == source.length() }
        assertTrue(source.exists())
        assertEquals("fixture", target.readText())
    }
}
