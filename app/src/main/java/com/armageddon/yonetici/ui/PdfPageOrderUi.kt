package com.armageddon.yonetici.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import com.armageddon.yonetici.R
import com.armageddon.yonetici.data.PdfWork
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Occurrence ID, not page index: advanced order strings may intentionally repeat pages. */
internal data class PdfOrderItem(val id: Int, val choice: PdfWork.PageChoice)
internal object PdfOrderModel {
    fun parse(order: String, pageCount: Int): List<PdfOrderItem> =
        PdfWork.parseOrder(order, pageCount).mapIndexed { n, choice -> PdfOrderItem(n, choice) }

    fun dragDelta(pixels: Float, rowStride: Float): Int =
        if (!pixels.isFinite() || !rowStride.isFinite() || rowStride <= 0) 0 else (pixels / rowStride).roundToInt()

    fun move(items: List<PdfOrderItem>, id: Int, delta: Int): List<PdfOrderItem> {
        val from = items.indexOfFirst { it.id == id }
        if (from < 0 || items.size < 2) return items
        val to = (from.toLong() + delta).coerceIn(0L, items.lastIndex.toLong()).toInt()
        if (to == from) return items
        return items.toMutableList().apply { add(to, removeAt(from)) }
    }

    fun remove(items: List<PdfOrderItem>, id: Int): List<PdfOrderItem> =
        if (items.size <= 1) items else items.filterNot { it.id == id }.takeIf { it.isNotEmpty() } ?: items

    fun serialize(items: List<PdfOrderItem>, pageCount: Int): String {
        require(items.isNotEmpty() && items.size <= PdfWork.MAX_PAGES)
        require(items.map { it.id }.distinct().size == items.size)
        val order = items.joinToString(",") { item ->
            val p = item.choice
            (p.index + 1).toString() + if (p.rotation == 0) "" else ":${p.rotation}"
        }
        // The save entry point accepts exactly this grammar; validate with the same parser.
        require(PdfWork.parseOrder(order, pageCount) == items.map { it.choice })
        return order
    }
}

private const val THUMB_PIXELS = 45_000L
private const val INPUT_BYTES = 120_000_000L
private const val TOTAL_BYTES = 240_000_000L
private val thumbPermits = Semaphore(2)
private data class PdfThumbSource(val file: File, val pages: Int)

/** Private input copies share the save limits; thumbnail work never modifies a source. */
private class PdfThumbDocument(val sources: List<PdfThumbSource>) {
    val count = sources.fold(0) { n, source -> Math.addExact(n, source.pages) }
    fun thumb(choice: PdfWork.PageChoice): Bitmap {
        require(choice.index in 0 until count)
        var localPage = choice.index
        val source = sources.first { s ->
            if (localPage < s.pages) true else { localPage -= s.pages; false }
        }
        val fd = ParcelFileDescriptor.open(source.file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try { PdfRenderer(fd) } catch (e: Throwable) { fd.close(); throw e }
        renderer.use { r ->
            r.openPage(localPage).use { page ->
                val (w, h) = PdfWork.bitmapSize(page.width, page.height, 160, THUMB_PIXELS)
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                try {
                    bitmap.eraseColor(AndroidColor.WHITE)
                    val matrix = Matrix().apply { setScale(w.toFloat() / page.width, h.toFloat() / page.height) }
                    val clip = android.graphics.Rect(0, 0, w, h)
                    PdfWork.drawWithFallback(bitmap,
                        { page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) },
                        { page.render(bitmap, clip, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) })
                    if (choice.rotation == 0) return bitmap
                    return Bitmap.createBitmap(bitmap, 0, 0, w, h, Matrix().apply {
                        postRotate(choice.rotation.toFloat())
                    }, true).also { if (it !== bitmap) bitmap.recycle() }
                } catch (error: Throwable) {
                    bitmap.recycle()
                    throw error
                }
            }
        }
    }
}

private suspend fun prepareThumbs(context: Context, first: File?, uris: List<Uri>, folder: File): PdfThumbDocument {
    val files = listOfNotNull(first) + PdfWork.copyInputs(context, uris, folder)
    require(files.isNotEmpty() && files.size <= PdfWork.MAX_PAGES)
    require(files.all { it.isFile && it.length() in 1..INPUT_BYTES })
    require(files.sumOf { it.length() } <= TOTAL_BYTES)
    val sources = files.map { f ->
        kotlin.coroutines.coroutineContext.ensureActive()
        PdfThumbSource(f, PdfWork.Reader(f).use { it.count }.also { require(it > 0) })
    }
    return PdfThumbDocument(sources)
}

/** Dedicated modal keeps dragging isolated from the parent tool's scroll and preserves its save flow. */
@Composable
internal fun PdfPageOrderDialog(first: File?, uris: List<Uri>, original: String, onApply: (String) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    var input by remember { mutableStateOf(original) }
    var items by remember { mutableStateOf<List<PdfOrderItem>>(emptyList()) }
    var invalid by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val document by produceState<Result<PdfThumbDocument>?>(null, first, uris, attempt) {
        value = null
        val folder = File(context.cacheDir, "pdf-thumbs-${UUID.randomUUID()}")
        try {
            val ready = withContext(Dispatchers.IO) {
                check(folder.mkdir())
                prepareThumbs(context, first, uris, folder)
            }
            value = Result.success(ready)
            awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            value = Result.failure(e)
        } finally {
            // Only our private, generated spool; input files are never deleted.
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { folder.deleteRecursively() }
        }
    }
    val doc = document?.getOrNull()
    LaunchedEffect(doc) {
        if (doc == null) items = emptyList()
        else {
            val parsed = runCatching { PdfOrderModel.parse(original, doc.count) }
            items = parsed.getOrDefault(emptyList())
            invalid = parsed.isFailure
        }
    }
    fun applyInput() {
        val d = doc ?: return
        val parsed = runCatching { PdfOrderModel.parse(input, d.count) }
        invalid = parsed.isFailure
        parsed.getOrNull()?.let { items = it; input = PdfOrderModel.serialize(it, d.count) }
    }
    fun update(next: List<PdfOrderItem>) {
        val d = doc ?: return
        items = next
        input = PdfOrderModel.serialize(next, d.count)
        invalid = false
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth(.96f).fillMaxHeight(.94f), shape = RoundedCornerShape(20.dp), color = ak.bg) {
            Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.por_title), style = MaterialTheme.typography.titleLarge)
                when {
                    document == null -> {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    }
                    doc == null -> {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.por_error), color = MaterialTheme.colorScheme.error)
                            TextButton({ attempt++ }) { Text(stringResource(R.string.por_retry)) }
                        }
                    }
                    else -> {
                        Text(stringResource(R.string.por_summary, doc.count, items.size), color = ak.dim)
                        if (doc.count > PdfWork.MAX_PAGES) Text(stringResource(R.string.por_large, PdfWork.MAX_PAGES), color = ak.blueText)
                        OutlinedTextField(input, { input = it.take(3000); invalid = false },
                            label = { Text(stringResource(R.string.pdf_page_order)) },
                            placeholder = { Text("3,1,2:90,4-6") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        TextButton(::applyInput) { Text(stringResource(R.string.por_apply_range)) }
                        if (invalid) Text(stringResource(R.string.por_invalid), color = MaterialTheme.colorScheme.error)
                        Text(stringResource(R.string.por_drag_hint), color = ak.dim, style = MaterialTheme.typography.bodySmall)
                        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                                PdfOrderRow(doc, doc::thumb, item, index, items.lastIndex,
                                    { delta -> update(PdfOrderModel.move(items, item.id, delta)) },
                                    { update(PdfOrderModel.remove(items, item.id)) })
                            }
                        }
                    }
                }
                HorizontalDivider(color = ak.line)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClose) { Text(stringResource(R.string.cancel)) }
                    // Typed edits must first be applied to the visible selection; never save stale rows.
                    val currentOrder = doc?.let { d -> runCatching { PdfOrderModel.serialize(items, d.count) }.getOrNull() }
                    val inputMatches = doc?.let { d -> runCatching { PdfOrderModel.parse(input, d.count).map { it.choice } == items.map { it.choice } }.getOrDefault(false) } ?: false
                    Button({ currentOrder?.let(onApply) }, enabled = currentOrder != null && inputMatches && !invalid) {
                        Text(stringResource(R.string.por_use_order))
                    }
                }
            }
        }
    }
}

@Composable
internal fun PdfOrderRow(previewIdentity: Any, render: (PdfWork.PageChoice) -> Bitmap,
                         item: PdfOrderItem, index: Int, last: Int, onMove: (Int) -> Unit, onDelete: () -> Unit) {
    val thumbnail by produceState<Result<Bitmap>?>(null, previewIdentity, item.choice) {
        value = try {
            Result.success(thumbPermits.withPermit { withContext(Dispatchers.IO) { render(item.choice) } })
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { Result.failure(e) }
    }
    val currentMove by rememberUpdatedState(onMove)
    val stride = with(LocalDensity.current) { 102.dp.toPx() }
    var drag by remember(item.id) { mutableFloatStateOf(0f) }
    var dragging by remember(item.id) { mutableStateOf(false) }
    val page = item.choice.index + 1
    Row(Modifier.fillMaxWidth().height(96.dp).zIndex(if (dragging) 1f else 0f)
        .offset { IntOffset(0, drag.roundToInt()) }.background(ak.card, RoundedCornerShape(12.dp)).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!LocalTv.current) {
            val handleLabel = stringResource(R.string.por_drag_page, page)
            Box(Modifier.width(44.dp).fillMaxHeight().semantics { contentDescription = handleLabel }
                .pointerInput(item.id, stride) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { dragging = true; drag = 0f },
                        onDrag = { change, amount -> change.consume(); drag += amount.y },
                        onDragCancel = { drag = 0f; dragging = false },
                        onDragEnd = {
                            val delta = PdfOrderModel.dragDelta(drag, stride)
                            drag = 0f; dragging = false
                            currentMove(delta)
                        })
                }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.DragHandle, null, tint = ak.blueText)
            }
        }
        Box(Modifier.width(56.dp).height(84.dp), contentAlignment = Alignment.Center) {
            when {
                thumbnail == null -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                thumbnail?.isFailure == true -> {
                    val error = stringResource(R.string.por_thumb_error)
                    Text("!", color = MaterialTheme.colorScheme.error, modifier = Modifier.semantics { contentDescription = error })
                }
                else -> thumbnail?.getOrNull()?.let { bitmap ->
                    Image(bitmap.asImageBitmap(), stringResource(R.string.page_n, page),
                        Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.por_position, index + 1, page), style = MaterialTheme.typography.bodyMedium)
            if (item.choice.rotation != 0) Text("${item.choice.rotation}°", color = ak.dim)
        }
        Ic(Icons.Rounded.ArrowUpward, stringResource(R.string.por_up, page), { onMove(-1) }, enabled = index > 0)
        Ic(Icons.Rounded.ArrowDownward, stringResource(R.string.por_down, page), { onMove(1) }, enabled = index < last)
        Ic(Icons.Rounded.DeleteOutline, stringResource(R.string.por_delete, page), onDelete, enabled = last > 0)
    }
}
