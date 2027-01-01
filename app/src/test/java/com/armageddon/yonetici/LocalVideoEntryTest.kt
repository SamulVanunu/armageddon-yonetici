package com.armageddon.yonetici

import android.net.Uri
import android.os.Environment
import androidx.core.content.FileProvider
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.mp4.Mp4Extractor
import com.armageddon.yonetici.data.Category
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.Kind
import com.armageddon.yonetici.ui.Screen
import com.armageddon.yonetici.ui.Vm
import com.armageddon.yonetici.ui.mediaItem
import com.armageddon.yonetici.ui.playerExternalIntent
import com.armageddon.yonetici.ui.preparePlayerQueue
import com.armageddon.yonetici.ui.uriOf
import org.junit.Assert.*
import org.junit.Test
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class)
@OptIn(UnstableApi::class)
class LocalVideoEntryTest {
    private val app get() = RuntimeEnvironment.getApplication() as App

    @Before fun setup() {
        // Vm.hasAccess() invokes Environment.isExternalStorageManager(), which needs
        // a real primary-volume fixture under Robolectric, just like the screen tests.
        org.robolectric.shadows.ShadowEnvironment.addExternalDir("ext")
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.os.storage.StorageManager::class.java))
            .addStorageVolume(org.robolectric.shadows.StorageVolumeBuilder(
                "0", Environment.getExternalStorageDirectory(), "Dahili",
                android.os.Process.myUserHandle(), Environment.MEDIA_MOUNTED
            ).setIsPrimary(true).build())
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.app.AppOpsManager::class.java))
            .setMode("android:manage_external_storage", android.os.Process.myUid(), app.packageName, android.app.AppOpsManager.MODE_ALLOWED)
        org.robolectric.Shadows.shadowOf(app.packageManager)
            .setPackagesForUid(android.os.Process.myUid(), app.packageName)
        // Register the actual FileProvider using the merged manifest metadata;
        // don't replace its open logic with a mock stream.
        val authority = app.packageName + ".files"
        val info = requireNotNull(app.packageManager.resolveContentProvider(
            authority, android.content.pm.PackageManager.GET_META_DATA
        ))
        val provider = FileProvider().apply { attachInfo(app, info) }
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(authority, provider)
    }

    @Test fun selectedH264FileRoutesToItsOwnMediaItemAndExtractor() {
        val folder = File(app.cacheDir, "local-video-entry").apply { mkdirs() }
        val source = requireNotNull(javaClass.getResourceAsStream("/local-video-h264.mp4")).use { it.readBytes() }
        val selected = File(folder, "Video ğ #2.MP4").apply { writeBytes(source) }
        val other = File(folder, "other.mp4").apply { writeBytes(byteArrayOf(0)) }
        val vm = Vm(app)
        val item = FileItem.from(selected)
        assertEquals(Kind.VIDEO, item.kind)
        // Search/filter/recents can omit the tapped item from the current sibling list.
        assertTrue(vm.view(item, listOf(FileItem.from(other))))
        val screen = vm.screen as Screen.Player
        assertEquals(selected.path, screen.paths[screen.index])
        val data = requireNotNull(mediaItem(app, screen.paths[screen.index], true).localConfiguration)
        assertEquals(Uri.fromFile(selected), data.uri)
        val ds = FileDataSource()
        try {
            val length = ds.open(DataSpec.Builder().setUri(data.uri).build())
            assertEquals(source.size.toLong(), length)
            val input = DefaultExtractorInput(ds, 0L, length)
            val extractor = Mp4Extractor()
            try { assertTrue("Media3 must recognize the actual H.264 MP4 container", extractor.sniff(input)) }
            finally { extractor.release() }
            input.resetPeekPosition()
            val bytes = ByteArray(16)
            input.readFully(bytes, 0, bytes.size)
            assertArrayEquals(source.copyOf(16), bytes)
        } finally { ds.close() }
        val uri = uriOf(app, selected.path)
        assertEquals("content", uri.scheme)
        val exported = app.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
        assertArrayEquals(source, exported)
        val intent = playerExternalIntent(uri, selected.path)
        assertEquals("video/mp4", intent.type)
        assertEquals(uri, intent.clipData!!.getItemAt(0).uri)
        assertTrue(intent.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertFalse(intent.flags and android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0)
    }

    @Test fun videoQueueMaintainsTappedIndexAndDeduplicatesPaths() {
        val folder = File(app.cacheDir, "video-queue").apply { mkdirs() }
        val first = FileItem.from(File(folder, "first.mp4").apply { writeBytes(byteArrayOf(1)) })
        val second = FileItem.from(File(folder, "second.mp4").apply { writeBytes(byteArrayOf(2)) })
        val audio = FileItem.from(File(folder, "audio.mp3").apply { writeBytes(byteArrayOf(3)) })
        val vm = Vm(app)
        assertTrue(vm.view(second, listOf(first, audio, second, second)))
        val screen = vm.screen as Screen.Player
        assertEquals(listOf(first.path, second.path), screen.paths)
        assertEquals(1, screen.index)
    }
    @Test fun categoryQueueKeepsTappedVideoAndDefersAllSidecarDiscovery() {
        val folder = File(app.cacheDir, "category-video-entry").apply { mkdirs() }
        val source = requireNotNull(javaClass.getResourceAsStream("/local-video-h264.mp4")).use { it.readBytes() }
        val selected = FileItem.from(File(folder, "selected.MP4").apply { writeBytes(source) })
        // A broad category is not the same as a single folder: sibling entries can
        // refer to unavailable storage and thousands of other directories.
        val entries = List(5000) { n ->
            if (n == 3217) selected else FileItem("/missing-category-$n/clip.mp4", "clip.mp4", false, 1L, 0L)
        }
        val vm = Vm(app)
        vm.open(Screen.Files(Category.VIDEOS))
        assertTrue(vm.view(selected, entries))
        val screen = vm.screen as Screen.Player
        assertTrue(screen.fromCategory)
        assertEquals(3217, screen.index)
        val builds = mutableListOf<Pair<String, Boolean>>()
        val queue = preparePlayerQueue(screen.paths, screen.index, !screen.secure && !screen.fromCategory) { path, subtitles ->
            builds.add(path to subtitles)
            mediaItem(app, path, subtitles)
        }
        assertEquals(5000, queue.size)
        assertEquals(selected.path to false, builds.first())
        assertEquals(0, builds.count { it.second })
        val uri = requireNotNull(queue[screen.index].localConfiguration).uri
        assertEquals(Uri.fromFile(selected.file), uri)
        // Optional sidecar discovery is a separate step for the selected item.
        // No reads of distant/missing sibling folders are required to open it.
        File(folder, "selected.tr.srt").writeText("1\n00:00:00,000 --> 00:00:01,000\nFixture\n")
        assertTrue(queue[screen.index].localConfiguration!!.subtitleConfigurations.isEmpty())
        assertEquals(1, mediaItem(app, selected.path, true).localConfiguration!!.subtitleConfigurations.size)
        val ds = FileDataSource()
        try {
            val length = ds.open(DataSpec.Builder().setUri(uri).build())
            assertEquals(source.size.toLong(), length)
            val extractor = Mp4Extractor()
            try { assertTrue(extractor.sniff(DefaultExtractorInput(ds, 0L, length))) }
            finally { extractor.release() }
        } finally { ds.close() }
        vm.back()
        vm.openFolder(folder.path)
        assertTrue(vm.view(selected, listOf(selected)))
        assertFalse((vm.screen as Screen.Player).fromCategory)
    }

}
