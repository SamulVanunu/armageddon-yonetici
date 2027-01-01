package com.armageddon.yonetici

import android.os.Environment
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import com.armageddon.yonetici.data.*
import com.armageddon.yonetici.ui.*
import kotlinx.coroutines.CompletableDeferred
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
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "tr-w393dp-h851dp-xhdpi", application = App::class)
class FileUi2ScreenTest {
    @get:Rule val rule = createComposeRule()
    private val app get() = RuntimeEnvironment.getApplication() as App
    private lateinit var vm: Vm
    private lateinit var root: File

    @Before fun setup() {
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.AppOpsManager::class.java)).setMode("android:manage_external_storage", android.os.Process.myUid(), app.packageName, android.app.AppOpsManager.MODE_ALLOWED)
        org.robolectric.shadows.ShadowEnvironment.addExternalDir("ext")
        root = Environment.getExternalStorageDirectory()
        root.mkdirs()
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.os.storage.StorageManager::class.java)).addStorageVolume(org.robolectric.shadows.StorageVolumeBuilder("0", root, "Dahili", android.os.Process.myUserHandle(), Environment.MEDIA_MOUNTED).setIsPrimary(true).build())
        org.robolectric.Shadows.shadowOf(app.packageManager).setPackagesForUid(android.os.Process.myUid(), app.packageName)
        vm = Vm(app)
    }

    private fun until(condition: () -> Boolean) = rule.waitUntil(12000) {
        org.robolectric.shadows.ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
        condition()
    }
    private fun hasText(s: String) = rule.onAllNodesWithText(s).fetchSemanticsNodes().isNotEmpty()

    @Test fun documentsDistinguishLoadingErrorRetryAndEmpty() {
        val result = CompletableDeferred<List<FileItem>>()
        val attempts = AtomicInteger()
        rule.setContent {
            ArmageddonTheme(true) {
                FilesScreen(vm, "Belgeler", Category.DOCS, true, null) {
                    if (attempts.incrementAndGet() == 1) result.await() else emptyList()
                }
            }
        }
        until { hasText("Dosyalar yükleniyor…") }
        result.completeExceptionally(IOException("fixture provider error"))
        until { hasText("Dosyalar yüklenemedi") }
        rule.onNodeWithText("Tekrar dene").performClick()
        until { hasText("Burada henüz bir şey yok") }
        assertEquals(2, attempts.get())
    }

    @Test @Config(qualifiers = "tr-w960dp-h540dp-land-television-xhdpi")
    fun tvCategoryFailureOffersRetry() {
        val attempts = AtomicInteger()
        rule.setContent {
            CompositionLocalProvider(LocalTv provides true) {
                ArmageddonTheme(true) {
                    FilesScreen(vm, "Belgeler", Category.DOCS, true, null) {
                        if (attempts.incrementAndGet() == 1) throw IOException("fixture error") else emptyList()
                    }
                }
            }
        }
        until { hasText("Dosyalar yüklenemedi") }
        rule.onNodeWithText("Tekrar dene").performClick()
        until { hasText("Burada henüz bir şey yok") }
        assertEquals(2, attempts.get())
    }

    @Test fun backupProgressUsesActualStateAndCancelRequest() {
        val gate = CountDownLatch(1)
        try {
            vm.ops.run(R.string.op_backup, { _: Unit -> null }) { p ->
                p.total = 100
                p.file("Yedek fixture")
                p.add(25)
                gate.await(20, TimeUnit.SECONDS)
                p.check()
            }
            rule.setContent {
                ArmageddonTheme(true) {
                    val state by vm.ops.state.collectAsState()
                    state?.let { BackupProgressCard(it) { vm.ops.cancel() } }
                }
            }
            until { hasText("Yedek fixture") && hasText("%25") }
            rule.onNodeWithText("İptal").performClick()
            until { vm.ops.state.value?.cancelRequested == true }
            assertTrue(hasText("Güvenle durduruluyor…"))
        } finally {
            gate.countDown()
        }
        until { vm.ops.state.value == null }
    }

    @Test fun compactFileMenuCopyPreservesSourceAndDestructiveActions() {
        val sample = File(root, "menu-ui.txt").apply { writeText("sample") }
        val item = FileItem.from(sample)
        var closed = false
        rule.setContent { ArmageddonTheme(true) { FileMenuSheet(vm, item) { closed = true } } }
        until { hasText("Kopyala") && hasText("Silme işlemleri") }
        rule.onNodeWithText("Kopyala").performClick()
        rule.runOnIdle {
            assertTrue(closed)
            assertEquals(listOf(sample), vm.clip?.files)
            assertFalse(vm.clip!!.cut)
            assertEquals("sample", sample.readText())
        }
    }
    private fun clickCategoryVideo(grid: Boolean) {
        val folder = File(root, "Movies").apply { mkdirs() }
        val sample = File(folder, "category-video.mp4").apply {
            // Native-graphics Robolectric isolates this test class's resource loader.
            // Gradle runs unit tests in the app module; use the same tracked MP4
            // fixture as the real extractor test, without relying on that loader.
            val fixture = File("src/test/resources/local-video-h264.mp4")
            check(fixture.isFile) { "Missing category playback fixture: ${fixture.absolutePath}" }
            writeBytes(fixture.readBytes())
        }
        val second = File(root, "Download/other.mp4").apply {
            parentFile!!.mkdirs(); writeBytes(byteArrayOf(1))
        }
        val items = listOf(FileItem.from(sample), FileItem.from(second))
        vm.prefs.update { it.copy(grid = grid) }
        vm.open(Screen.Files(Category.VIDEOS))
        rule.setContent {
            CompositionLocalProvider(LocalFileMenu provides FileMenu({ f, all ->
                assertTrue(vm.view(f, all))
            }, {})) {
                ArmageddonTheme(true) {
                    FilesScreen(vm, "Videolar", Category.VIDEOS, true, null) { items }
                }
            }
        }
        until { hasText(sample.name) }
        rule.onNodeWithText(sample.name).performTouchInput { click() }
        rule.runOnIdle {
            val player = vm.screen as Screen.Player
            assertEquals(sample.path, player.paths[player.index])
            assertTrue(player.fromCategory)
            assertEquals(items.map { it.path }, player.paths)
        }
    }

    @Test fun categoryVideoListTapRoutesToSelectedPlayer() = clickCategoryVideo(false)
    @Test fun categoryVideoGridTapRoutesToSelectedPlayer() = clickCategoryVideo(true)

}
