package com.armageddon.yonetici.ui

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.Kind
import com.armageddon.yonetici.data.kindOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

@Composable
fun ImageScreen(vm: Vm, s: Screen.Images) {
    val pager = rememberPagerState(s.index) { s.paths.size }
    var bars by remember { mutableStateOf(true) }
    val c = LocalContext.current
    val path = s.paths[pager.currentPage.coerceIn(s.paths.indices)]
    val tv = LocalTv.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (tv) { kotlinx.coroutines.delay(80); runCatching { focus.requestFocus() } } }
    val keys = Modifier.onPreviewKeyEvent { e ->
        val step = when (e.key) { Key.DirectionRight -> 1; Key.DirectionLeft -> -1; else -> 0 }
        when {
            step != 0 -> { if (e.type == KeyEventType.KeyDown) scope.launch { pager.animateScrollToPage((pager.currentPage + step).coerceIn(s.paths.indices)) }; true }
            isOk(e.key) -> { if (e.type == KeyEventType.KeyUp) bars = !bars; true }
            else -> false
        }
    }.focusRequester(focus).focusable()
    Box(Modifier.fillMaxSize().background(Color.Black).then(if (tv) keys else Modifier)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { s.paths[it] }) { i -> ZoomImage(s.paths[i], pager.settledPage == i) { bars = !bars } }
        if (bars) Box(Modifier.background(Color(0xB3000000))) {
            ArmageddonTheme(true) {
                TopBar(File(path).name, { vm.back() }) {
                    if (!s.secure && !tv) {
                        val item = FileItem.from(File(path))
                        Ic(Icons.Outlined.Share, stringResource(R.string.share), { share(c, listOf(item)) })
                        Ic(Icons.Outlined.Delete, stringResource(R.string.delete), { vm.back(); vm.delete(listOf(item)) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoomImage(path: String, active: Boolean, onTap: () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var off by remember { mutableStateOf(Offset.Zero) }
    var failed by remember { mutableStateOf(false) }
    if (!active && scale != 1f) { scale = 1f; off = Offset.Zero }
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures(onDoubleTap = { p ->
                if (scale > 1f) { scale = 1f; off = Offset.Zero } else { scale = 2.5f; off = (Offset(size.width / 2f, size.height / 2f) - p) * 1.5f }
            }, onTap = { onTap() })
        }.pointerInput(Unit) {
            // Tek parmakla, büyütme yokken hareketi sayfa değiştirmeye bırakır.
            awaitEachGesture {
                awaitFirstDown(false)
                do {
                    val e = awaitPointerEvent()
                    if (e.changes.count { it.pressed } > 1 || scale > 1f) {
                        val old = scale
                        scale = (scale * e.calculateZoom()).coerceIn(1f, 8f)
                        val center = e.calculateCentroid(false).let { if (it == Offset.Unspecified) Offset.Zero else it - Offset(size.width / 2f, size.height / 2f) }
                        val mx = size.width * (scale - 1) / 2; val my = size.height * (scale - 1) / 2
                        val o = (off - center) * (scale / old) + center + e.calculatePan()
                        off = Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
                        e.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                } while (e.changes.any { it.pressed })
            }
        }, contentAlignment = Alignment.Center,
    ) {
        if (failed) ArmageddonTheme(true) { Empty(Icons.Rounded.BrokenImage, stringResource(R.string.cannot_show)) }
        else AsyncImage(File(path), File(path).name, Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = off.x; translationY = off.y }, contentScale = ContentScale.Fit,
            onState = { if (it is AsyncImagePainter.State.Error) failed = true })
    }
}

/** Altyazıyı oynatıcının okuyabildiği UTF-8'e çevirir; eski Türkçe altyazılarda harfler bozulmaz. */
private fun subtitle(c: android.content.Context, video: File, f: File, first: Boolean): MediaItem.SubtitleConfiguration? = runCatching {
    if (f.length() > 8_000_000) return null
    val ext = f.extension.lowercase()
    val out = File(File(c.cacheDir, "archive_open").apply { mkdirs() }, "alt_" + Integer.toHexString((f.path + f.lastModified()).hashCode()) + "." + ext)
    if (!out.exists()) out.writeText(decodeText(f.readBytes()))
    val lang = com.armageddon.yonetici.data.Subtitles.language(video, f)
    MediaItem.SubtitleConfiguration.Builder(android.net.Uri.fromFile(out))
        .setMimeType(when (ext) { "vtt" -> MimeTypes.TEXT_VTT; "ass", "ssa" -> MimeTypes.TEXT_SSA; else -> MimeTypes.APPLICATION_SUBRIP })
        .setLanguage(lang).setLabel(f.name).setSelectionFlags(if (first) androidx.media3.common.C.SELECTION_FLAG_DEFAULT else 0).build()
}.getOrNull()

fun mediaItem(c: android.content.Context, path: String, subs: Boolean): MediaItem {
    val v = File(path)
    val b = MediaItem.Builder().setUri(android.net.Uri.fromFile(v))
    if (subs && kindOf(v.name) == Kind.VIDEO) {
        val mine = java.util.Locale.getDefault().language
        val l = com.armageddon.yonetici.data.Subtitles.find(v).sortedByDescending { com.armageddon.yonetici.data.Subtitles.language(v, it) == mine }
        b.setSubtitleConfigurations(l.mapIndexedNotNull { i, f -> subtitle(c, v, f, i == 0) })
    }
    return b.build()
}

private class PdfDoc(path: String) {
    private val fd = ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
    private val r = try { PdfRenderer(fd) } catch (t: Throwable) { fd.close(); throw t }
    private val lock = Mutex()
    private var closed = false
    val ratios: List<Float> = List(r.pageCount) { i -> r.openPage(i).use { it.height.toFloat() / it.width } }
    suspend fun page(i: Int, w: Int): Bitmap? = lock.withLock {
        if (closed) return null
        r.openPage(i).use { p ->
            Bitmap.createBitmap(w, (w * ratios[i]).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888).also { it.eraseColor(android.graphics.Color.WHITE); p.render(it, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
        }
    }
    suspend fun close() = lock.withLock { if (!closed) { closed = true; r.close(); fd.close() } }
}

@Composable
fun PdfScreen(vm: Vm, s: Screen.Pdf) {
    val doc by produceState<Result<PdfDoc>?>(null, s.path) { value = withContext(Dispatchers.IO) { runCatching { PdfDoc(s.path) } } }
    DisposableEffect(doc) { onDispose { doc?.getOrNull()?.let { d -> Thread { kotlinx.coroutines.runBlocking { d.close() } }.start() } } }
    val list = rememberLazyListState()
    var zoom by remember { mutableFloatStateOf(1f) }
    val c = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        val d = doc?.getOrNull()
        TopBar(File(s.path).name, { vm.back() }) {
            if (d != null) Text("${(list.firstVisibleItemIndex + 1).coerceAtMost(d.ratios.size)}/${d.ratios.size}", Modifier.padding(horizontal = 10.dp), color = ak.dim, fontSize = 15.sp)
            if (!s.secure) Ic(Icons.Outlined.Share, stringResource(R.string.share), { share(c, listOf(FileItem.from(File(s.path)))) })
        }
        when {
            doc == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            d == null -> Empty(Icons.Rounded.PictureAsPdf, stringResource(R.string.cannot_show), stringResource(R.string.pdf_locked)) { if (!s.secure) MainBtn(stringResource(R.string.open_with), { if (!openExternal(c, s.path)) vm.ops.say(vm.app.loc.getString(R.string.no_app)) }) }
            else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                val w = maxWidth * zoom
                val px = with(LocalDensity.current) { w.roundToPx() }.coerceAtMost(2600)
                LazyColumn(
                    Modifier.tvScroll(list).fillMaxHeight().horizontalScroll(rememberScrollState()).width(w).pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown(false)
                            do { val e = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); if (e.changes.count { it.pressed } > 1) { zoom = (zoom * e.calculateZoom()).coerceIn(1f, 4f); e.changes.forEach { it.consume() } } } while (e.changes.any { it.pressed })
                        }
                    }, list, PaddingValues(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(d.ratios) { i, ratio ->
                        var bmp by remember { mutableStateOf<Bitmap?>(null) }
                        androidx.compose.runtime.LaunchedEffect(px) { if (bmp != null) kotlinx.coroutines.delay(200); bmp = withContext(Dispatchers.IO) { runCatching { d.page(i, px) }.getOrNull() } ?: bmp }
                        Box(Modifier.width(w).height(w * ratio).background(Color.White)) { bmp?.let { Image(it.asImageBitmap(), stringResource(R.string.page_n, i + 1), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) } }
                    }
                }
            }
        }
    }
}

private const val TEXT_LIMIT = 2_000_000

/** Önce UTF-8 dener; olmazsa eski Türkçe Windows kodlamasına geçer. */
fun decodeText(b: ByteArray, cutOff: Boolean = false): String {
    fun strict(cs: Charset, bytes: ByteArray) = runCatching { cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString() }.getOrNull()
    if (b.size > 1 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
    if (b.size > 1 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
    // Kırpılan dosyada son harf yarım kalmış olabilir.
    for (cut in 0..(if (cutOff) 3 else 0)) if (b.size >= cut) strict(Charsets.UTF_8, b.copyOf(b.size - cut))?.let { return it.removePrefix("\uFEFF") }
    return String(b, runCatching { Charset.forName("windows-1254") }.getOrDefault(Charsets.ISO_8859_1))
}

@Composable
fun TextScreen(vm: Vm, s: Screen.Text) {
    val f = File(s.path)
    val c = LocalContext.current
    val lines by produceState<List<String>?>(null, s.path) {
        value = withContext(Dispatchers.IO) { runCatching { f.inputStream().use { i -> val b = ByteArray(minOf(f.length(), TEXT_LIMIT.toLong()).toInt()); java.io.DataInputStream(i).readFully(b); decodeText(b, f.length() > TEXT_LIMIT) }.lines() }.getOrDefault(emptyList()) }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar(f.name, { vm.back() }) { if (!s.secure) Ic(Icons.Outlined.Share, stringResource(R.string.share), { share(c, listOf(FileItem.from(f))) }) }
        if (f.length() > TEXT_LIMIT) Text(stringResource(R.string.text_cut), Modifier.padding(horizontal = 20.dp, vertical = 6.dp), color = ak.dim, fontSize = 14.sp)
        val mono = f.extension.lowercase() !in listOf("txt", "md", "srt", "vtt")
        lines?.let { l ->
            val ls = rememberLazyListState()
            SelectionContainer { LazyColumn(Modifier.tvScroll(ls).fillMaxSize(), ls, contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 40.dp)) { itemsIndexed(l) { _, t -> Text(t, Modifier.fillMaxWidth(), color = ak.text, fontSize = if (mono) 14.sp else 16.sp, lineHeight = if (mono) 20.sp else 24.sp, fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default) } } }
        }
    }
}
