package com.armageddon.yonetici.ui

import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** One bounded page at a time; render failure is visibly different from a blank valid page. */
@Composable
fun PdfScreen(vm: Vm, s: Screen.Pdf) {
    val context = LocalContext.current
    val file = remember(s.path) { File(s.path) }
    val positionKey = remember(s.path, s.secure) {
        if (s.secure) null else MessageDigest.getInstance("SHA-256")
            .digest((s.path + ":" + file.length() + ":" + file.lastModified()).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
    val prefs = remember(context) { context.getSharedPreferences("pdf_positions", 0) }
    var index by remember(s.path, s.secure) { mutableIntStateOf(positionKey?.let { prefs.getInt(it, 0) } ?: 0) }
    var openAttempt by remember(s.path) { mutableIntStateOf(0) }
    var zoom by remember(s.path) { mutableFloatStateOf(1f) }
    var showTools by remember { mutableStateOf(false) }
    var goto by remember { mutableStateOf(false) }
    val doc by produceState<Result<PdfWork.Reader>?>(null, s.path, openAttempt) {
        value = null
        var reader: PdfWork.Reader? = null
        try {
            val opened = withContext(Dispatchers.IO) {
                try {
                    val r = PdfWork.Reader(file)
                    reader = r
                    require(r.count > 0)
                    Result.success(r)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Result.failure(e) }
            }
            value = opened
            awaitCancellation()
        } finally { withContext(NonCancellable + Dispatchers.IO) { reader?.close() } }
    }
    val reader = doc?.getOrNull()
    // Don't call a closed/native renderer from the display path during disposal.
    val total = remember(reader) { reader?.count ?: 0 }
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
    Column(Modifier.fillMaxSize()) {
        TopBar(file.name, { vm.back() }) {
            if (!s.secure) {
                Ic(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.open_with), openAnother)
                Ic(Icons.Rounded.Build, stringResource(R.string.pdf_tools), { showTools = true })
                Ic(Icons.Outlined.Share, stringResource(R.string.share), { share(context, listOf(FileItem.from(file))) })
            }
        }

        when {
            doc == null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            reader == null -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Empty(Icons.Rounded.PictureAsPdf, stringResource(R.string.cannot_show), stringResource(R.string.pdf_locked)) {
                    TextButton({ openAttempt++ }) { Text(stringResource(R.string.try_again)) }
                    if (!s.secure) TextButton(openAnother) { Text(stringResource(R.string.open_with)) }
                }
            }
            else -> {
                // Buttons remain usable on TV and non-touch devices; gestures are optional.
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    TextButton({ move(current - 1) }, enabled = current > 0) { Text(stringResource(R.string.previous)) }
                    TextButton({ goto = true }) { Text("${current + 1}/$total") }
                    TextButton({ move(current + 1) }, enabled = current + 1 < total) { Text(stringResource(R.string.next)) }
                    TextButton({ zoom = (zoom / 1.25f).coerceAtLeast(1f) }) { Text("−") }
                    TextButton({ zoom = (zoom * 1.25f).coerceAtMost(4f) }) { Text("+") }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val width = maxWidth
                    val px = with(LocalDensity.current) { (width * zoom).roundToPx() }.coerceIn(1, 2600)
                    var renderAttempt by remember(reader, current) { mutableIntStateOf(0) }
                    val page by produceState<Result<Bitmap>?>(null, reader, current, px, renderAttempt) {
                        value = null
                        value = withContext(Dispatchers.IO) {
                            try { Result.success(reader.page(current, px)) }
                            catch (e: CancellationException) { throw e }
                            catch (e: Exception) { Result.failure(e) }
                        }
                    }
                    when {
                        page == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        page?.isFailure == true -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Empty(Icons.Rounded.PictureAsPdf, stringResource(R.string.pdf_page_failed), stringResource(R.string.pdf_page_error_detail)) {
                                TextButton({ renderAttempt++ }) { Text(stringResource(R.string.try_again)) }
                                if (!s.secure) TextButton(openAnother) { Text(stringResource(R.string.open_with)) }
                            }
                        }
                        else -> page?.getOrNull()?.let { b ->
                            // Aspect-ratio always reflects rendered content; no infinite height constraint.
                            val w = width * zoom
                            val h = w * (b.height.toFloat() / b.width)
                            Box(Modifier.fillMaxSize().pointerInput(reader, current) {
                                detectTransformGestures { _, _, z, _ -> zoom = (zoom * z).coerceIn(1f, 4f) }
                            }.verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()),
                                contentAlignment = Alignment.TopCenter) {
                                Image(b.asImageBitmap(), stringResource(R.string.page_n, current + 1),
                                    Modifier.width(w).height(h).background(Color.White), contentScale = ContentScale.FillBounds)
                            }
                        }
                    }
                }
            }
        }
    }
    if (showTools && !s.secure) PdfToolsDialog(file) { showTools = false }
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

private fun opName(op: PdfWork.Operation): Int = when (op) {
    PdfWork.Operation.COPY -> R.string.pdf_copy
    PdfWork.Operation.SPLIT -> R.string.pdf_split
    PdfWork.Operation.IMAGES -> R.string.pdf_to_images
    PdfWork.Operation.SMALL_COPY -> R.string.pdf_small_copy
    PdfWork.Operation.PHOTOS -> R.string.pdf_from_images
    PdfWork.Operation.TEXT -> R.string.pdf_from_text
}

@Composable
fun PdfToolsDialog(initial: File? = null, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var op by remember(initial) { mutableStateOf(if (initial != null) PdfWork.Operation.COPY else PdfWork.Operation.PHOTOS) }
    var documents by remember { mutableStateOf(emptyList<Uri>()) }
    var photos by remember { mutableStateOf(emptyList<Uri>()) }
    var order by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var inputText by remember { mutableStateOf("") }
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
    val pdfMode = !photoMode && !textMode
    val selected = when { photoMode -> photos; pdfMode -> documents; else -> emptyList() }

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
        busy = true; failed = false; outcome = null
        job = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    @Suppress("DEPRECATION")
                    val folder = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                    if (!folder.exists()) folder.mkdirs()
                    PdfWork.create(context.applicationContext, sources, uris, folder, options)
                }
                outcome = result
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { failed = true }
            finally { busy = false; job = null }
        }
    }
    Dialog(onDismissRequest = { if (!busy) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, dismissOnBackPress = !busy)) {
        Surface(Modifier.fillMaxWidth(.95f).fillMaxHeight(.92f), color = ak.bg, shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Text(stringResource(R.string.pdf_tools), style = MaterialTheme.typography.titleLarge)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.pdf_tools_description), color = ak.dim)
                    PdfWork.Operation.entries.forEach { mode ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = mode == op, enabled = !busy, onClick = { op = mode; outcome = null; failed = false })
                            TextButton({ op = mode; outcome = null; failed = false }, enabled = !busy) { Text(stringResource(opName(mode))) }
                        }
                    }
                    if (pdfMode) Text(stringResource(R.string.pdf_raster_warning), color = ak.dim)
                    if (pdfMode && initial != null) Text(stringResource(R.string.pdf_first_file, initial.name))
                    if (!textMode) {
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
                                TextButton({ moveSelected(i, -1) }, enabled = !busy && i > 0) { Text("↑") }
                                TextButton({ moveSelected(i, 1) }, enabled = !busy && i < selected.lastIndex) { Text("↓") }
                                TextButton({ replaceSelection(selected.filterIndexed { j, _ -> i != j }) }, enabled = !busy) { Text("×") }
                            }
                        }
                    }
                    if (pdfMode) {
                        OutlinedTextField(order, { order = it.take(3000) }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.pdf_page_order)) }, placeholder = { Text("3,1,2:90,4-6") }, singleLine = true)
                        Text(stringResource(R.string.pdf_page_order_hint), color = ak.dim)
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
                    if (!textMode) {
                        Text(stringResource(R.string.pdf_quality, quality.toInt()))
                        Slider(quality, { quality = it }, valueRange = 40f..95f, enabled = !busy)
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (failed) Text(stringResource(R.string.pdf_tool_failed), color = MaterialTheme.colorScheme.error)
                    outcome?.let { Text(stringResource(R.string.pdf_saved, it.name), color = ak.text) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ if (busy) job?.cancel() else onClose() }) { Text(stringResource(if (busy) R.string.cancel else R.string.pdf_close)) }
                    Button(::start, enabled = !busy && when {
                        textMode -> inputText.isNotBlank()
                        photoMode -> photos.isNotEmpty()
                        else -> initial != null || documents.isNotEmpty()
                    }) { Text(stringResource(R.string.pdf_save_copy)) }
                }
            }
        }
    }
}
