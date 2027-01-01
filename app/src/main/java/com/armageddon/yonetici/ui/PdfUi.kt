package com.armageddon.yonetici.ui

import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.CallSplit
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.BorderColor
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.FileItem
import com.armageddon.yonetici.data.PdfWork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.roundToInt

/** One bounded page at a time. File identity is the composition key, never a stale preceding page. */
@Composable
fun PdfScreen(vm: Vm, s: Screen.Pdf) = key(s.path, s.secure) { PdfReaderContent(vm, s) }

@Composable
private fun PdfReaderContent(vm: Vm, s: Screen.Pdf) {
    val context = LocalContext.current
    val file = remember(s.path) { File(s.path) }
    val positionKey = remember(s.path, s.secure) {
        if (s.secure) null else MessageDigest.getInstance("SHA-256")
            .digest((s.path + ":" + file.length() + ":" + file.lastModified()).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
    val prefs = remember(context) { context.getSharedPreferences("pdf_positions", 0) }
    var index by remember { mutableIntStateOf(positionKey?.let { prefs.getInt(it, 0) } ?: 0) }
    var openAttempt by remember { mutableIntStateOf(0) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var showTools by remember { mutableStateOf(false) }
    var goto by remember { mutableStateOf(false) }
    var drawPage by remember { mutableStateOf<Int?>(null) }
    val doc by key(openAttempt) {
        produceState<Result<Pair<PdfWork.Reader, Int>>?>(null, openAttempt) {
            var owned: PdfWork.Reader? = null
            try {
                value = withContext(Dispatchers.IO) {
                    try {
                        val r = PdfWork.Reader(file)
                        owned = r
                        val count = r.count
                        require(count > 0)
                        Result.success(r to count)
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        owned?.close(); owned = null
                        Result.failure(e)
                    }
                }
                awaitCancellation()
            } finally { withContext(NonCancellable + Dispatchers.IO) { owned?.close() } }
        }
    }
    val reader = doc?.getOrNull()?.first
    val total = doc?.getOrNull()?.second ?: 0
    val current = if (total > 0) index.coerceIn(0, total - 1) else 0
    LaunchedEffect(reader, current) {
        if (reader != null && positionKey != null) {
            val edit = prefs.edit()
            if (!prefs.contains(positionKey) && prefs.all.size >= 200) edit.clear()
            edit.putInt(positionKey, current).apply()
        }
    }
    fun move(i: Int) {
        if (total > 0) { index = i.coerceIn(0, total - 1); zoom = 1f }
    }
    val openAnother = { if (!openExternal(context, s.path)) vm.ops.say(vm.app.loc.getString(R.string.no_app)) }
    Column(Modifier.fillMaxSize().background(ak.bg)) {
        TopBar(file.name, { vm.back() }) {
            if (!s.secure) {
                Ic(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.open_with), openAnother)
                Ic(Icons.Rounded.Build, stringResource(R.string.pdf_tools), { showTools = true })
                Ic(Icons.Outlined.Share, stringResource(R.string.share), { share(context, listOf(FileItem.from(file))) })
            }
        }

        when {
            doc == null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                PdfProgress(stringResource(R.string.pdf_opening))
            }
            reader == null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Empty(Icons.Rounded.PictureAsPdf, stringResource(R.string.cannot_show), stringResource(R.string.pdf_locked)) {
                    TextButton({ openAttempt++ }) { Text(stringResource(R.string.try_again)) }
                    if (!s.secure) TextButton(openAnother) { Text(stringResource(R.string.open_with)) }
                }
            }
            else -> {
                val renderMutex = remember(reader) { Mutex() }
                // A page change resets all display state immediately; only a same-page zoom update keeps its bitmap.
                key(reader, current) {
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(ak.card)) {
                        val width = (maxWidth - 24.dp).coerceAtLeast(1.dp)
                        val basePx = with(LocalDensity.current) { width.roundToPx() }.coerceAtLeast(1)
                        val requestedPx = PdfWork.previewWidth(basePx, zoom)
                        var renderPx by remember(basePx) { mutableIntStateOf(PdfWork.previewWidth(basePx, 1f)) }
                        var renderAttempt by remember { mutableIntStateOf(0) }
                        var page by remember { mutableStateOf<Result<PdfWork.Preview>?>(null) }
                        var rendering by remember { mutableStateOf(true) }
                        var refreshFailed by remember { mutableStateOf(false) }
                        // A continuous pinch only changes layout; render a bounded resolution tier when the gesture settles.
                        LaunchedEffect(requestedPx) { delay(180); renderPx = requestedPx }
                        LaunchedEffect(renderPx, renderAttempt) {
                            rendering = true; refreshFailed = false
                            val rendered = renderMutex.withLock {
                                withContext(Dispatchers.IO) {
                                    try { Result.success(reader.preview(current, renderPx)) }
                                    catch (e: CancellationException) { throw e }
                                    catch (e: Exception) { Result.failure(e) }
                                }
                            }
                            if (rendered.isFailure && page?.isSuccess == true) refreshFailed = true else page = rendered
                            rendering = false
                        }
                        when {
                            page == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                PdfProgress(stringResource(R.string.pdf_rendering, current + 1))
                            }
                            page?.isFailure == true -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                PdfPageError(s.secure, { renderAttempt++ }, openAnother)
                            }
                            else -> page?.getOrNull()?.let { preview ->
                                val b = preview.bitmap
                                val ratio = b.height.toFloat() / b.width
                                val w = minOf(width * zoom, 3600.dp / ratio).coerceAtLeast(1.dp)
                                val h = (w * ratio).coerceAtLeast(1.dp)
                                Column(Modifier.fillMaxSize()) {
                                    if (preview.blank || refreshFailed) {
                                        PdfNotice(
                                            stringResource(if (refreshFailed) R.string.pdf_refresh_failed else R.string.pdf_blank_notice),
                                            { renderAttempt++ },
                                            if (s.secure) null else openAnother)
                                    }
                                    if (rendering) LinearProgressIndicator(Modifier.fillMaxWidth())
                                    Box(Modifier.weight(1f).fillMaxWidth().pointerInput(reader, current) {
                                        awaitEachGesture {
                                            awaitFirstDown(requireUnconsumed = false)
                                            do {
                                                val event = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                                                if (event.changes.count { it.pressed } > 1) {
                                                    zoom = (zoom * event.calculateZoom()).coerceIn(1f, 4f)
                                                    event.changes.forEach { it.consume() }
                                                }
                                            } while (event.changes.any { it.pressed })
                                        }
                                    }.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp),
                                        contentAlignment = Alignment.TopCenter) {
                                        Surface(Modifier.width(w).height(h), color = Color.White, shadowElevation = 4.dp,
                                            border = BorderStroke(1.dp, ak.line)) {
                                            Image(b.asImageBitmap(), stringResource(R.string.page_n, current + 1),
                                                Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                PdfReaderToolbar(current, total, zoom, !s.secure && !LocalTv.current,
                    { move(current - 1) }, { move(current + 1) }, { goto = true },
                    { zoom = (zoom / 1.25f).coerceAtLeast(1f) }, { zoom = (zoom * 1.25f).coerceAtMost(4f) },
                    { zoom = 1f }, { drawPage = current })
            }
        }
    }
    if (showTools && !s.secure) PdfToolsDialogInternal(file, total.takeIf { it > 0 }) { showTools = false }
    if (!s.secure) drawPage?.let { PdfAnnotationDialog(file, it) { drawPage = null } }
    if (goto && total > 0) {
        var number by remember { mutableStateOf((current + 1).toString()) }
        val target = number.toIntOrNull()?.takeIf { it in 1..total }
        AlertDialog(onDismissRequest = { goto = false }, title = { Text(stringResource(R.string.pdf_goto)) },
            text = { OutlinedTextField(number, { number = it.take(8) }, label = { Text("1–$total") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)) },
            confirmButton = { TextButton({ target?.let { move(it - 1); goto = false } }, enabled = target != null) { Text(stringResource(R.string.pdf_go)) } },
            dismissButton = { TextButton({ goto = false }) { Text(stringResource(R.string.cancel)) } })
    }
}

@Composable
private fun PdfProgress(label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CircularProgressIndicator(Modifier.size(34.dp))
        Text(label, color = ak.dim, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun PdfPageError(secure: Boolean, retry: () -> Unit, open: () -> Unit) {
    Empty(Icons.Rounded.PictureAsPdf, stringResource(R.string.pdf_page_failed), stringResource(R.string.pdf_page_error_detail)) {
        Button(retry) { Text(stringResource(R.string.try_again)) }
        if (!secure) TextButton(open) { Text(stringResource(R.string.open_with)) }
    }
}

@Composable
internal fun PdfNotice(message: String, retry: () -> Unit, open: (() -> Unit)?) {
    Surface(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), color = ak.cardHi,
        shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, ak.line)) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Info, null, Modifier.size(20.dp), tint = ak.blueText)
                Text(message, Modifier.weight(1f), color = ak.text, style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(retry) { Text(stringResource(R.string.try_again)) }
                open?.let { TextButton(it) { Text(stringResource(R.string.open_with)) } }
            }
        }
    }
}

@Composable
internal fun PdfReaderToolbar(page: Int, count: Int, zoom: Float, canDraw: Boolean,
                              previous: () -> Unit, next: () -> Unit, go: () -> Unit,
                              zoomOut: () -> Unit, zoomIn: () -> Unit, reset: () -> Unit, draw: () -> Unit) {
    val pageLabel = stringResource(R.string.pdf_page_counter, page + 1, count)
    val zoomLabel = stringResource(R.string.pdf_zoom_percent, (zoom * 100).roundToInt())
    Surface(color = ak.bar, shadowElevation = 6.dp, modifier = Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)) {
            val navigation: @Composable () -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Ic(Icons.Rounded.ChevronLeft, stringResource(R.string.previous), previous, enabled = page > 0)
                    TextButton(go, modifier = Modifier.semantics { contentDescription = pageLabel }) {
                        Text("${page + 1} / $count", color = ak.blueText, fontWeight = FontWeight.SemiBold)
                    }
                    Ic(Icons.Rounded.ChevronRight, stringResource(R.string.next), next, enabled = page + 1 < count)
                }
            }
            val controls: @Composable () -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Ic(Icons.Rounded.ZoomOut, stringResource(R.string.pdf_zoom_out), zoomOut, enabled = zoom > 1f)
                    TextButton(reset, modifier = Modifier.semantics { contentDescription = zoomLabel }) {
                        Text("${(zoom * 100).roundToInt()}%", color = ak.text)
                    }
                    Ic(Icons.Rounded.ZoomIn, stringResource(R.string.pdf_zoom_in), zoomIn, enabled = zoom < 4f)
                    if (canDraw) Ic(Icons.Rounded.Edit, stringResource(R.string.pdf_draw), draw, tint = ak.blueText)
                }
            }
            if (maxWidth < 410.dp) Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                navigation(); HorizontalDivider(color = ak.line); controls()
            } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                navigation(); Spacer(Modifier.width(12.dp)); controls()
            }
        }
    }
}

private fun opName(op: PdfWork.Operation): Int = when (op) {
    PdfWork.Operation.COPY -> R.string.pdf_copy
    PdfWork.Operation.SPLIT -> R.string.pdf_split
    PdfWork.Operation.IMAGES -> R.string.pdf_to_images
    PdfWork.Operation.SMALL_COPY -> R.string.pdf_small_copy
    PdfWork.Operation.PHOTOS -> R.string.pdf_from_images
    PdfWork.Operation.TEXT -> R.string.pdf_from_text
    PdfWork.Operation.REMOVE_PASSWORD -> R.string.pdf_remove_password
}

private fun opTitle(op: PdfWork.Operation): Int = when (op) {
    PdfWork.Operation.COPY -> R.string.pdf_tile_pages
    PdfWork.Operation.SPLIT -> R.string.pdf_tile_split
    PdfWork.Operation.IMAGES -> R.string.pdf_tile_export
    PdfWork.Operation.SMALL_COPY -> R.string.pdf_tile_small
    PdfWork.Operation.PHOTOS -> R.string.pdf_tile_photos
    PdfWork.Operation.TEXT -> R.string.pdf_tile_text
    PdfWork.Operation.REMOVE_PASSWORD -> R.string.pdf_tile_unlock
}

private fun opIcon(op: PdfWork.Operation): ImageVector = when (op) {
    PdfWork.Operation.COPY -> Icons.Rounded.MergeType
    PdfWork.Operation.SPLIT -> Icons.Rounded.CallSplit
    PdfWork.Operation.IMAGES -> Icons.Rounded.Image
    PdfWork.Operation.SMALL_COPY -> Icons.Rounded.Compress
    PdfWork.Operation.PHOTOS -> Icons.Rounded.PhotoLibrary
    PdfWork.Operation.TEXT -> Icons.Rounded.TextFields
    PdfWork.Operation.REMOVE_PASSWORD -> Icons.Rounded.LockOpen
}

@Composable
private fun PdfToolCard(op: PdfWork.Operation, selected: Boolean, enabled: Boolean, modifier: Modifier, choose: () -> Unit) {
    OutlinedCard(onClick = choose, enabled = enabled, modifier = modifier.heightIn(min = 104.dp),
        shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, if (selected) ak.blue else ak.line),
        colors = CardDefaults.outlinedCardColors(containerColor = if (selected) ak.blue.copy(alpha = .13f) else ak.card)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(12.dp), color = ak.blue.copy(alpha = .13f)) {
                    Icon(opIcon(op), null, Modifier.padding(9.dp).size(24.dp), tint = ak.blueText)
                }
                if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(19.dp), tint = ak.blueText)
            }
            Text(stringResource(opTitle(op)), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun PdfToolCatalog(selected: PdfWork.Operation, enabled: Boolean, supportUnlock: Boolean, choose: (PdfWork.Operation) -> Unit) {
    val categories = listOf(
        R.string.pdf_group_create to listOf(PdfWork.Operation.PHOTOS, PdfWork.Operation.TEXT),
        R.string.pdf_group_edit to listOf(PdfWork.Operation.COPY, PdfWork.Operation.SPLIT),
        R.string.pdf_group_export to (listOf(PdfWork.Operation.IMAGES, PdfWork.Operation.SMALL_COPY) +
            if (supportUnlock) listOf(PdfWork.Operation.REMOVE_PASSWORD) else emptyList())
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cols = if (maxWidth >= 660.dp) 3 else 2
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            for ((heading, items) in categories) {
                Text(stringResource(heading), Modifier.padding(top = 5.dp), color = ak.dim, fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.labelLarge)
                for (row in items.chunked(cols)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (op in row) PdfToolCard(op, selected == op, enabled, Modifier.weight(1f)) { choose(op) }
                        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfInfoCard(message: String, icon: ImageVector = Icons.Rounded.Info) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = ak.cardHi) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Icon(icon, null, Modifier.size(20.dp), tint = ak.blueText)
            Text(message, color = ak.dim, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun PdfToolsDialog(initial: File? = null, onClose: () -> Unit) = PdfToolsDialogInternal(initial, null, onClose)

@Composable
private fun PdfToolsDialogInternal(initial: File?, initialPageCount: Int?, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var op by remember(initial) { mutableStateOf(if (initial != null) PdfWork.Operation.COPY else PdfWork.Operation.PHOTOS) }
    var catalog by remember(initial) { mutableStateOf(true) }
    var documents by remember { mutableStateOf(emptyList<Uri>()) }
    var photos by remember { mutableStateOf(emptyList<Uri>()) }
    var order by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var inputText by remember { mutableStateOf("") }
    var knownPassword by remember { mutableStateOf("") }
    var rotate by remember { mutableIntStateOf(0) }
    var quality by remember { mutableFloatStateOf(85f) }
    var letter by remember { mutableStateOf(false) }
    var landscape by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var outcome by remember { mutableStateOf<File?>(null) }
    var failed by remember { mutableStateOf(false) }
    var cameraTemp by remember { mutableStateOf<File?>(null) }
    val cameraFiles = remember { mutableListOf<File>() }
    val photoMode = op == PdfWork.Operation.PHOTOS
    val textMode = op == PdfWork.Operation.TEXT
    val removeMode = op == PdfWork.Operation.REMOVE_PASSWORD
    val pdfMode = !photoMode && !textMode
    val selected = when {
        removeMode -> if (initial == null) documents.take(1) else emptyList()
        photoMode -> photos
        pdfMode -> documents
        else -> emptyList()
    }

    val choosePdfs = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        documents = (documents + it).distinct().take(PdfWork.MAX_PAGES - if (initial != null) 1 else 0)
        outcome = null; failed = false
    }
    val choosePhotos = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) {
        photos = (photos + it).distinct().take(PdfWork.MAX_PAGES); outcome = null; failed = false
    }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val f = cameraTemp
        cameraTemp = null
        if (f != null) {
            if (ok && f.length() > 0 && photos.size < PdfWork.MAX_PAGES) {
                cameraFiles += f
                photos = photos + FileProvider.getUriForFile(context, context.packageName + ".files", f)
            } else f.delete()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            cameraFiles.forEach { it.delete() }
            cameraTemp?.delete()
        }
    }

    fun replaceSelection(list: List<Uri>) {
        if (photoMode) photos = list else documents = list
        outcome = null
    }
    fun moveSelected(index: Int, delta: Int) {
        val copy = selected.toMutableList()
        val other = index + delta
        if (other in copy.indices) { val item = copy[index]; copy[index] = copy[other]; copy[other] = item; replaceSelection(copy) }
    }
    fun start() {
        if (busy) return
        val options = PdfWork.Options(op, order, rotate,
            (if (letter) PdfWork.LETTER else PdfWork.A4).let { if (landscape) it.landscape() else it },
            quality.toInt(), note, inputText)
        val sources = if (pdfMode && initial != null) listOf(initial) else emptyList()
        val uris = selected.toList()
        val password = if (removeMode) knownPassword else ""
        knownPassword = ""
        busy = true; failed = false; outcome = null
        job = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    if (!folder.exists()) folder.mkdirs()
                    PdfWork.create(context.applicationContext, sources, uris, folder, options, password)
                }
                outcome = result
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { failed = true }
            finally { busy = false; job = null }
        }
    }
    fun back() {
        if (!busy) {
            if (catalog) onClose()
            else { catalog = true; knownPassword = ""; outcome = null; failed = false }
        }
    }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, dismissOnBackPress = !busy)) {
        Surface(Modifier.fillMaxWidth(.96f).fillMaxHeight(.94f), color = ak.bg, shape = RoundedCornerShape(20.dp)) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!catalog) Ic(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.pdf_change_tool), ::back, enabled = !busy)
                    else Icon(Icons.Rounded.PictureAsPdf, null, tint = ak.blueText, modifier = Modifier.size(30.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(if (catalog) R.string.pdf_tools else opTitle(op)),
                            fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(if (catalog) R.string.pdf_choose_tool else R.string.pdf_configure),
                            color = ak.dim, style = MaterialTheme.typography.bodySmall)
                    }
                    Ic(Icons.Rounded.Close, stringResource(R.string.pdf_close), onClose, enabled = !busy)
                }
                HorizontalDivider(color = ak.line)
                key(catalog, op) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (catalog) {
                            PdfInfoCard(stringResource(R.string.pdf_tools_description))
                            PdfToolCatalog(op, !busy, android.os.Build.VERSION.SDK_INT >= 35) {
                                op = it; knownPassword = ""; outcome = null; failed = false; catalog = false
                            }
                        } else {
                            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), color = ak.card,
                                border = BorderStroke(1.dp, ak.line)) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(opIcon(op), null, tint = ak.blueText, modifier = Modifier.size(28.dp))
                                    Text(stringResource(opName(op)), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                }
                            }
                    if (pdfMode && !removeMode) PdfInfoCard(stringResource(R.string.pdf_raster_warning))
                    if (pdfMode && !removeMode && initialPageCount != null && initialPageCount > PdfWork.MAX_PAGES) PdfInfoCard(stringResource(R.string.pdf_large_select_pages, initialPageCount))
                    if (pdfMode && initial != null) PdfInfoCard(stringResource(R.string.pdf_first_file, initial.name), Icons.Rounded.PictureAsPdf)
                    if (!textMode && !(removeMode && initial != null)) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                            TextButton({ if (photoMode) choosePhotos.launch(arrayOf("image/*")) else choosePdfs.launch(arrayOf("application/pdf")) }, enabled = !busy) {
                                Text(stringResource(if (photoMode) R.string.pdf_select_images else R.string.pdf_select_pdfs))
                            }
                            if (photoMode && !LocalTv.current) TextButton({
                                val f = File(context.cacheDir, "pdf-camera-${UUID.randomUUID()}.jpg")
                                try {
                                    check(f.createNewFile())
                                    cameraTemp = f
                                    takePhoto.launch(FileProvider.getUriForFile(context, context.packageName + ".files", f))
                                } catch (e: Exception) { cameraTemp = null; f.delete(); failed = true }
                            }, enabled = !busy && cameraTemp == null && photos.size < PdfWork.MAX_PAGES) { Text(stringResource(R.string.pdf_camera)) }
                        }
                        selected.forEachIndexed { i, u ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("${i + 1}. " + (u.lastPathSegment?.substringAfterLast('/')?.takeLast(55) ?: "…"), Modifier.weight(1f), maxLines = 1)
                                TextButton({ moveSelected(i, -1) }, modifier = Modifier.semantics { contentDescription = context.getString(R.string.pdf_move_up) }, enabled = !busy && i > 0) { Text("↑") }
                                TextButton({ moveSelected(i, 1) }, modifier = Modifier.semantics { contentDescription = context.getString(R.string.pdf_move_down) }, enabled = !busy && i < selected.lastIndex) { Text("↓") }
                                TextButton({ replaceSelection(selected.filterIndexed { j, _ -> i != j }) }, modifier = Modifier.semantics { contentDescription = context.getString(R.string.pdf_remove_input) }, enabled = !busy) { Text("×") }
                            }
                        }
                    }
                    if (removeMode) {
                        PdfInfoCard(stringResource(R.string.pdf_password_warning), Icons.Rounded.LockOpen)
                        OutlinedTextField(knownPassword, { knownPassword = it.take(256) }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.pdf_known_password)) }, singleLine = true,
                            visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    }
                    if (pdfMode && !removeMode) {
                        OutlinedTextField(order, { order = it.take(3000) }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.pdf_page_order)) }, placeholder = { Text("3,1,2:90,4-6") }, singleLine = true)
                        Text(stringResource(R.string.pdf_page_order_hint), color = ak.dim, style = MaterialTheme.typography.bodySmall)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.pdf_rotate))
                            TextButton({ rotate = (rotate + 90) % 360 }, enabled = !busy) { Text("$rotate° ↻") }
                        }
                        OutlinedTextField(note, { note = it.take(140) }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.pdf_note)) }, singleLine = true)
                    }
                    if (!pdfMode) {
                        Text(stringResource(R.string.pdf_paper))
                        Row {
                            TextButton({ letter = false }, enabled = !busy) { Text(if (!letter) "✓ A4" else "A4") }
                            TextButton({ letter = true }, enabled = !busy) { Text(if (letter) "✓ Letter" else "Letter") }
                            TextButton({ landscape = !landscape }, enabled = !busy) {
                                Text(stringResource(if (landscape) R.string.pdf_landscape else R.string.pdf_portrait))
                            }
                        }
                    }
                    if (textMode) OutlinedTextField(inputText, { inputText = it.take(PdfWork.MAX_TEXT) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp),
                        label = { Text(stringResource(R.string.pdf_text)) }, minLines = 4)
                    if (!textMode && !removeMode) {
                        Text(stringResource(R.string.pdf_quality, quality.toInt()))
                        Slider(quality, { quality = it }, valueRange = 40f..95f, enabled = !busy)
                    }
                    if (failed) Text(stringResource(R.string.pdf_tool_failed), color = MaterialTheme.colorScheme.error)
                    outcome?.let { PdfInfoCard(stringResource(R.string.pdf_saved, it.name), Icons.Rounded.Check) }

                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (!catalog) Surface(color = ak.bar, shadowElevation = 4.dp) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton({ if (busy) job?.cancel() else back() }, Modifier.weight(1f)) {
                            Text(stringResource(if (busy) R.string.cancel else R.string.pdf_change_tool))
                        }
                        Button(::start, Modifier.weight(1f), enabled = !busy && when {
                            textMode -> inputText.isNotBlank()
                            photoMode -> photos.isNotEmpty()
                            removeMode -> knownPassword.isNotEmpty() && (initial != null || selected.isNotEmpty())
                            else -> (initial != null || documents.isNotEmpty()) &&
                                !(initialPageCount != null && initialPageCount > PdfWork.MAX_PAGES && order.isBlank())
                        }) { Text(stringResource(R.string.pdf_save_copy)) }
                    }
                }
            }
        }
    }

}


private fun markName(kind: PdfWork.MarkKind): Int = when (kind) {
    PdfWork.MarkKind.PEN -> R.string.pdf_pen
    PdfWork.MarkKind.HIGHLIGHT -> R.string.pdf_marker
    PdfWork.MarkKind.SIGNATURE -> R.string.pdf_visual_signature
}

/** Visual freehand marks on the selected PDF page. Never edits the original or claims a digital signature. */
@Composable
private fun PdfAnnotationDialog(source: File, page: Int, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preview by produceState<Result<Pair<Bitmap, Int>>?>(null, source, page) {
        value = withContext(Dispatchers.IO) {
            try { Result.success(PdfWork.Reader(source).use { it.page(page, 1100) to it.count }) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Result.failure(e) }
        }
    }
    var kind by remember { mutableStateOf(PdfWork.MarkKind.PEN) }
    var strokes by remember { mutableStateOf(emptyList<PdfWork.Stroke>()) }
    var active by remember { mutableStateOf(emptyList<PdfWork.MarkPoint>()) }
    var onlyPage by remember { mutableStateOf(false) }
    val documentPages = preview?.getOrNull()?.second ?: 0
    val large = documentPages > PdfWork.MAX_PAGES
    LaunchedEffect(large) { if (large) onlyPage = true }
    var busy by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var failed by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<File?>(null) }

    Dialog(onDismissRequest = { if (!busy) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !busy, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxWidth(.97f).fillMaxHeight(.96f), color = ak.bg, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.pdf_draw), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                        Text(stringResource(R.string.page_n, page + 1), style = MaterialTheme.typography.bodySmall, color = ak.dim)
                    }
                    Ic(Icons.Rounded.Close, stringResource(R.string.pdf_close), onClose, enabled = !busy)
                }
                Surface(Modifier.fillMaxWidth().padding(vertical = 6.dp), color = ak.cardHi, shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        PdfWork.MarkKind.entries.forEach { m ->
                            FilterChip(selected = kind == m, onClick = { kind = m; active = emptyList() },
                                enabled = !busy, label = { Text(stringResource(markName(m)), maxLines = 1) },
                                leadingIcon = {
                                    Icon(when (m) {
                                        PdfWork.MarkKind.PEN -> Icons.Rounded.Draw
                                        PdfWork.MarkKind.HIGHLIGHT -> Icons.Rounded.BorderColor
                                        PdfWork.MarkKind.SIGNATURE -> Icons.Rounded.Gesture
                                    }, null, Modifier.size(18.dp), tint = if (kind == m) ak.blueText else ak.dim)
                                },
                                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = ak.blue.copy(alpha = .18f)))
                        }
                        Ic(Icons.AutoMirrored.Rounded.Undo, stringResource(R.string.pdf_undo_mark), { strokes = strokes.dropLast(1); saved = null },
                            enabled = !busy && strokes.isNotEmpty())
                        Ic(Icons.Rounded.DeleteOutline, stringResource(R.string.pdf_clear_marks), { strokes = emptyList(); saved = null },
                            enabled = !busy && strokes.isNotEmpty())
                    }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(ak.card, RoundedCornerShape(12.dp)).padding(8.dp), contentAlignment = Alignment.Center) {
                    when {
                        preview == null -> PdfProgress(stringResource(R.string.pdf_rendering, page + 1))
                        preview?.isFailure == true -> Text(stringResource(R.string.pdf_page_failed))
                        else -> preview?.getOrNull()?.first?.let { b ->
                            val aspect = b.width.toFloat() / b.height
                            val width = minOf(maxWidth, maxHeight * aspect).coerceAtLeast(1.dp)
                            val height = (width / aspect).coerceAtLeast(1.dp)
                            Box(Modifier.width(width).height(height).background(Color.White)) {
                                Image(b.asImageBitmap(), stringResource(R.string.page_n, page + 1), Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                                Canvas(Modifier.fillMaxSize().pointerInput(kind, busy) {
                                    if (!busy) detectDragGestures(
                                        onDragStart = { p ->
                                            active = if (strokes.size < PdfWork.MAX_STROKES && strokes.sumOf { it.points.size } < PdfWork.MAX_POINTS)
                                                listOf(PdfWork.MarkPoint((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f))) else emptyList()
                                        },
                                        onDragCancel = { active = emptyList() },
                                        onDragEnd = {
                                            if (active.isNotEmpty()) {
                                                val next = strokes + PdfWork.Stroke(kind, active)
                                                if (runCatching { PdfWork.validateStrokes(next) }.isSuccess) strokes = next
                                                active = emptyList(); saved = null
                                            }
                                        }
                                    ) { change, _ ->
                                        if (active.isNotEmpty() && active.size < 1000 && strokes.sumOf { it.points.size } + active.size < PdfWork.MAX_POINTS) {
                                            active = active + PdfWork.MarkPoint((change.position.x / size.width).coerceIn(0f, 1f),
                                                (change.position.y / size.height).coerceIn(0f, 1f))
                                        }
                                        change.consume()
                                    }
                                }) {
                                    val previewStrokes = strokes + if (active.isNotEmpty()) listOf(PdfWork.Stroke(kind, active)) else emptyList()
                                    for (s in previewStrokes) {
                                        val color = when (s.kind) {
                                            PdfWork.MarkKind.PEN -> Color(0xFF141E28)
                                            PdfWork.MarkKind.HIGHLIGHT -> Color(0x77FFDF00)
                                            PdfWork.MarkKind.SIGNATURE -> Color(0xFF0A3A96)
                                        }
                                        val lineWidth = (size.width * if (s.kind == PdfWork.MarkKind.HIGHLIGHT) .022f else .005f).coerceAtLeast(1f)
                                        if (s.points.isNotEmpty()) {
                                            val path = androidx.compose.ui.graphics.Path().apply {
                                                moveTo(s.points[0].x * size.width, s.points[0].y * size.height)
                                                s.points.drop(1).forEach { lineTo(it.x * size.width, it.y * size.height) }
                                            }
                                            if (s.points.size == 1) {
                                                val p = s.points[0]
                                                drawCircle(color, lineWidth / 2, androidx.compose.ui.geometry.Offset(p.x * size.width, p.y * size.height))
                                            } else drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(lineWidth,
                                                cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (failed) Text(stringResource(R.string.pdf_tool_failed), color = MaterialTheme.colorScheme.error)
                saved?.let { Text(stringResource(R.string.pdf_saved, it.name), color = ak.text) }
                if (large) Text(stringResource(R.string.pdf_large_mark_page_only, documentPages), color = ak.blueText,
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(onlyPage || large, { onlyPage = it }, enabled = !busy && !large)
                    Text(stringResource(R.string.pdf_only_annotated_page), style = MaterialTheme.typography.bodyMedium)
                }
                Text(stringResource(R.string.pdf_draw_warning), color = ak.dim, style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(bottom = 5.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton({ if (busy) job?.cancel() else onClose() }, Modifier.weight(1f)) { Text(stringResource(if (busy) R.string.cancel else R.string.pdf_close)) }
                    Button({
                        if (busy || strokes.isEmpty()) return@Button
                        val options = PdfWork.Options(PdfWork.Operation.COPY, order = if (onlyPage || large) (page + 1).toString() else "",
                            marks = listOf(PdfWork.PageMarks(page, strokes)))
                        busy = true; failed = false; saved = null
                        job = scope.launch {
                            try {
                                saved = withContext(Dispatchers.IO) {
                                    @Suppress("DEPRECATION")
                                    val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                                    if (!folder.exists()) folder.mkdirs()
                                    PdfWork.create(context.applicationContext, listOf(source), emptyList(), folder, options)
                                }
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { failed = true }
                            finally { busy = false; job = null }
                        }
                    }, Modifier.weight(1f), enabled = !busy && strokes.isNotEmpty() && preview?.isSuccess == true) { Text(stringResource(R.string.pdf_save_copy)) }
                }
            }
        }
    }
}
