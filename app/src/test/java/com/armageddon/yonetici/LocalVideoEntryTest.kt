package com.armageddon.yonetici

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.mp4.Mp4Extractor
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.Kind
import com.armageddon.yonetici.ui.Screen
import com.armageddon.yonetici.ui.Vm
import com.armageddon.yonetici.ui.mediaItem
import com.armageddon.yonetici.ui.playerExternalIntent
import com.armageddon.yonetici.ui.uriOf
import org.junit.Assert.*
import org.junit.Test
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
}
