package com.armageddon.yonetici.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Save As preserves source documents. Explicit, confirmed Save may replace a source atomically.
 * Raster operations do not preserve text layers, links, forms, signatures or other PDF metadata. */
internal object PdfWork {
    const val MAX_PAGES = 100
    const val MAX_PIXELS = 3_000_000L
    private const val MAX_DIMENSION = 2800
    private const val MAX_INPUT_BYTES = 120_000_000L
    private const val MAX_TOTAL_INPUT_BYTES = 240_000_000L
    const val MAX_TEXT = 60_000

    data class PageChoice(val index: Int, val rotation: Int = 0)
    enum class MarkKind { PEN, HIGHLIGHT, SIGNATURE }
    data class MarkPoint(val x: Float, val y: Float)
    data class Stroke(val kind: MarkKind, val points: List<MarkPoint>)
    data class PageMarks(val page: Int, val strokes: List<Stroke>)

    const val MAX_STROKES = 80
    const val MAX_POINTS = 6000
    internal fun validateStrokes(strokes: List<Stroke>) {
        require(strokes.size <= MAX_STROKES && strokes.sumOf { it.points.size } <= MAX_POINTS)
        require(strokes.all { it.points.isNotEmpty() && it.points.all { p ->
            p.x.isFinite() && p.y.isFinite() && p.x in 0f..1f && p.y in 0f..1f
        } })
    }

    internal fun drawMarks(bitmap: Bitmap, strokes: List<Stroke>) {
        validateStrokes(strokes)
        val canvas = Canvas(bitmap)
        for (stroke in strokes) {
            val width = bitmap.width * if (stroke.kind == MarkKind.HIGHLIGHT) .022f else .005f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = when (stroke.kind) {
                    MarkKind.PEN -> Color.rgb(20, 30, 40)
                    MarkKind.HIGHLIGHT -> 0x77FFDF00
                    MarkKind.SIGNATURE -> Color.rgb(10, 58, 150)
                }
                style = Paint.Style.STROKE
                strokeWidth = width.coerceAtLeast(1f)
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val points = stroke.points
            val first = points.first()
            if (points.size == 1) {
                paint.style = Paint.Style.FILL
                canvas.drawCircle(first.x * bitmap.width, first.y * bitmap.height, paint.strokeWidth / 2, paint)
            } else {
                val path = android.graphics.Path().apply {
                    moveTo(first.x * bitmap.width, first.y * bitmap.height)
                    for (p in points.drop(1)) lineTo(p.x * bitmap.width, p.y * bitmap.height)
                }
                canvas.drawPath(path, paint)
            }
        }
    }

    data class Paper(val width: Int, val height: Int) {
        init { require(width in 100..1300 && height in 100..1300) }
        fun landscape() = Paper(height, width)
    }
    val A4 = Paper(595, 842)
    val LETTER = Paper(612, 792)

    /** Parse a 1-based page order. Examples: 3,1,2-4; 2:90,1:180. Blank = every page. */
    fun parseOrder(input: String, count: Int): List<PageChoice> {
        require(count > 0)
        require(input.length <= 3000)
        if (input.isBlank()) {
            require(count <= MAX_PAGES)
            return List(count) { PageChoice(it) }
        }
        val out = ArrayList<PageChoice>()
        for (token in input.split(',')) {
            val spec = token.trim().split(':')
            require(spec.size <= 2)
            val rotation = if (spec.size == 2) spec[1].trim().toIntOrNull() ?: error("rotation") else 0
            require(rotation in listOf(0, 90, 180, 270))
            val ends = spec[0].trim().split('-')
            require(ends.size in 1..2)
            val first = ends[0].trim().toIntOrNull() ?: error("page")
            val last = ends.getOrNull(1)?.trim()?.toIntOrNull() ?: if (ends.size == 1) first else error("page")
            require(first in 1..count && last in first..count)
            require(last.toLong() - first + 1 + out.size <= MAX_PAGES)
            for (i in first..last) out += PageChoice(i - 1, rotation)
        }
        require(out.isNotEmpty())
        return out
    }

    fun bitmapSize(width: Int, height: Int, desiredWidth: Int, maxPixels: Long = MAX_PIXELS): Pair<Int, Int> {
        require(width > 0 && height > 0 && desiredWidth > 0 && maxPixels in 1..MAX_PIXELS)
        val scale = minOf(desiredWidth.toDouble() / width, MAX_DIMENSION.toDouble() / width,
            MAX_DIMENSION.toDouble() / height, sqrt(maxPixels.toDouble() / (width.toLong() * height)))
        var w = (width * scale).toInt().coerceAtLeast(1)
        var h = (height * scale).toInt().coerceAtLeast(1)
        // Extreme aspect ratios must also respect the pixel limit after rounding to >=1.
        if (w.toLong() * h > maxPixels) {
            if (w > h) w = (maxPixels / h).toInt().coerceAtLeast(1)
            else h = (maxPixels / w).toInt().coerceAtLeast(1)
        }
        return w to h
    }

    /** Exact all-white check; a genuinely blank page is not a rendering exception. */
    internal fun looksBlank(bitmap: Bitmap): Boolean {
        val row = IntArray(bitmap.width)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            if (row.any { it != Color.WHITE }) return false
        }
        return true
    }

    /** Try framework fit first. Retry an explicit transform only for a blank/failed result.
     *  If fit gave a valid blank result but the fallback throws, keep the blank result. */
    internal fun drawWithFallback(bitmap: Bitmap, fit: () -> Unit, explicit: () -> Unit) {
        bitmap.eraseColor(Color.WHITE)
        val firstError = try { fit(); null } catch (e: Exception) { e }
        if (firstError == null && !looksBlank(bitmap)) return
        bitmap.eraseColor(Color.WHITE)
        try {
            explicit()
        } catch (e: Exception) {
            if (firstError != null) { e.addSuppressed(firstError); throw e }
            bitmap.eraseColor(Color.WHITE)
        }
    }

    /** Quantize actual rendering resolution so pinch gestures do not queue one render per frame. */
    internal fun previewWidth(basePixels: Int, zoom: Float): Int {
        require(basePixels > 0 && zoom.isFinite())
        val tier = when { zoom < 1.55f -> 1; zoom < 2.65f -> 2; else -> 3 }
        return (basePixels.toLong() * tier).coerceIn(1, 2600).toInt()
    }

    data class Preview(val bitmap: Bitmap, val blank: Boolean)

    class Reader(file: File) : AutoCloseable {
        private val renderer: PdfRenderer
        private var closed = false
        init {
            require(file.isFile)
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            renderer = try { PdfRenderer(fd) } catch (e: Throwable) { fd.close(); throw e }
        }
        val count: Int get() = synchronized(this) { check(!closed); renderer.pageCount }

        @Synchronized fun page(index: Int, desiredWidth: Int, rotation: Int = 0,
                               annotation: String = "", marks: List<Stroke> = emptyList()): Bitmap {
            check(!closed)
            require(rotation in listOf(0, 90, 180, 270))
            val bitmap = renderer.openPage(index).use { p ->
                val (w, h) = bitmapSize(p.width, p.height, desiredWidth)
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                try {
                    val m = Matrix().apply { setScale(w.toFloat() / p.width, h.toFloat() / p.height) }
                    val clip = android.graphics.Rect(0, 0, w, h)
                    drawWithFallback(b,
                        { p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) },
                        { p.render(b, clip, m, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) })
                    b
                } catch (e: Throwable) { b.recycle(); throw e }
            }
            try {
                if (annotation.isNotBlank()) {
                    val c = Canvas(bitmap)
                    val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.rgb(25, 45, 110)
                        textSize = (bitmap.width / 40f).coerceIn(10f, 42f)
                    }
                    val inset = bitmap.width * .02f
                    // Single short visual note, highlighted background, no cryptographic signature.
                    val note = annotation.take(140).replace('\n', ' ')
                    val clipped = note.take(p.breakText(note, true, (bitmap.width - 2 * inset).coerceAtLeast(1f), null))
                    if (clipped.isNotBlank()) {
                        val base = (bitmap.height - inset).coerceAtLeast(p.textSize)
                        c.drawRect(0f, (base - p.textSize * 1.35f).coerceAtLeast(0f),
                            bitmap.width.toFloat(), bitmap.height.toFloat(),
                            Paint().apply { color = Color.rgb(255, 247, 175) })
                        c.drawText(clipped, inset, base, p)
                    }
                }
                drawMarks(bitmap, marks)
                if (rotation == 0) return bitmap
                val m = Matrix().apply { postRotate(rotation.toFloat()) }
                return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true).also {
                    if (it !== bitmap) bitmap.recycle()
                }
            } catch (e: Throwable) { bitmap.recycle(); throw e }
        }

        fun preview(index: Int, desiredWidth: Int): Preview {
            val bitmap = page(index, desiredWidth)
            return try { Preview(bitmap, looksBlank(bitmap)) }
            catch (e: Throwable) { bitmap.recycle(); throw e }
        }

        @Synchronized override fun close() {
            if (!closed) { closed = true; renderer.close() } // PdfRenderer owns the descriptor.
        }
    }

    /** User-selected input URIs only. Spool privately, bound bytes, clean in finally. */
    suspend fun copyInputs(context: Context, uris: List<Uri>, folder: File): List<File> {
        require(uris.size <= MAX_PAGES)
        var total = 0L
        return uris.mapIndexed { index, uri ->
            coroutineContext.ensureActive()
            require(uri.scheme == "content")
            val f = File(folder, "input-$index")
            context.contentResolver.openInputStream(uri)?.use { from ->
                f.outputStream().use { to ->
                    val buffer = ByteArray(64 * 1024)
                    var len = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val n = from.read(buffer)
                        if (n < 0) break
                        if (n == 0) continue
                        len += n; total += n
                        require(len <= MAX_INPUT_BYTES && total <= MAX_TOTAL_INPUT_BYTES)
                        to.write(buffer, 0, n)
                    }
                }
            } ?: error("input")
            f
        }
    }

    private fun image(file: File, desiredWidth: Int): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0)
        val (w, h) = bitmapSize(bounds.outWidth, bounds.outHeight, desiredWidth)
        var sample = 1
        while (bounds.outWidth / sample > w * 2 || bounds.outHeight / sample > h * 2 ||
            bounds.outWidth.toLong() / sample * (bounds.outHeight / sample) > MAX_PIXELS * 2) {
            sample *= 2
        }
        val raw = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply {
            inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888
        }) ?: error("image")
        try {
            val orientation = runCatching { android.media.ExifInterface(file.path)
                .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1) }.getOrDefault(1)
            val sw = if (orientation in 5..8) h else w
            val sh = if (orientation in 5..8) w else h
            val canvasBitmap = Bitmap.createBitmap(sw, sh, Bitmap.Config.ARGB_8888)
            try {
                canvasBitmap.eraseColor(Color.WHITE)
                val c = Canvas(canvasBitmap)
                // Respect EXIF orientation, including mirrored camera images.
                val mat = Matrix().apply {
                    setScale(w.toFloat() / raw.width, h.toFloat() / raw.height)
                    when (orientation) {
                        2 -> { postScale(-1f, 1f); postTranslate(w.toFloat(), 0f) }
                        3 -> { postRotate(180f); postTranslate(w.toFloat(), h.toFloat()) }
                        4 -> { postScale(1f, -1f); postTranslate(0f, h.toFloat()) }
                        5 -> { postRotate(90f); postScale(-1f, 1f) }
                        6 -> { postRotate(90f); postTranslate(h.toFloat(), 0f) }
                        7 -> { postRotate(90f); postScale(1f, -1f); postTranslate(h.toFloat(), w.toFloat()) }
                        8 -> { postRotate(270f); postTranslate(0f, w.toFloat()) }
                    }
                }
                c.drawBitmap(raw, mat, Paint(Paint.FILTER_BITMAP_FLAG))
                return canvasBitmap
            } catch (e: Throwable) { canvasBitmap.recycle(); throw e }
        } finally { raw.recycle() }
    }

    // Write only image-based PDF pages, one JPEG at a time. Unlike PdfDocument for
    // a large photo album, this does not retain all decoded bitmaps simultaneously.
    private class Counting(private val target: OutputStream) : OutputStream() {
        var count = 0L; private set
        override fun write(b: Int) { target.write(b); count++ }
        override fun write(b: ByteArray, off: Int, len: Int) { target.write(b, off, len); count += len }
        override fun flush() = target.flush()
    }

    internal suspend fun rasterPdf(out: OutputStream, pages: Int, quality: Int,
                                   paper: Paper? = null, next: suspend (Int) -> Bitmap) {
        require(pages in 1..MAX_PAGES && quality in 40..95)
        val o = Counting(out)
        val offsets = LongArray(3 + pages * 3)
        fun text(s: String) { o.write(s.toByteArray(Charsets.US_ASCII)) }
        fun obj(n: Int, body: String) { offsets[n] = o.count; text("$n 0 obj\n$body\nendobj\n") }
        text("%PDF-1.4\n")
        o.write(byteArrayOf(37, -30, -29, -49, -45, 10)) // binary-content marker
        obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
        obj(2, "<< /Type /Pages /Count $pages /Kids [" + List(pages) { (3 + 3 * it).toString() + " 0 R" }.joinToString(" ") + "] >>")
        for (i in 0 until pages) {
            coroutineContext.ensureActive()
            val b = next(i)
            try {
                require(b.width.toLong() * b.height <= MAX_PIXELS)
                val jpg = java.io.ByteArrayOutputStream()
                require(b.compress(Bitmap.CompressFormat.JPEG, quality, jpg))
                // For PDF copies, use point dimensions proportional to the rendered page.
                val pw = paper?.width ?: 595
                val ph = paper?.height ?: (pw.toLong() * b.height / b.width).toInt().coerceIn(8, 2400)
                val scale = min((pw.toDouble()) / b.width, (ph.toDouble()) / b.height)
                val dw = (b.width * scale).roundToInt().coerceAtLeast(1)
                val dh = (b.height * scale).roundToInt().coerceAtLeast(1)
                val dx = (pw - dw) / 2; val dy = (ph - dh) / 2
                val p = 3 + i * 3; val img = p + 1; val contents = p + 2
                obj(p, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $pw $ph] /Resources << /XObject << /Im $img 0 R >> >> /Contents $contents 0 R >>")
                offsets[img] = o.count
                text("$img 0 obj\n<< /Type /XObject /Subtype /Image /Width ${b.width} /Height ${b.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${jpg.size()} >>\nstream\n")
                jpg.writeTo(o); text("\nendstream\nendobj\n")
                val command = "q\n$dw 0 0 $dh $dx $dy cm\n/Im Do\nQ\n"
                offsets[contents] = o.count
                text("$contents 0 obj\n<< /Length ${command.length} >>\nstream\n$command" + "endstream\nendobj\n")
            } finally { b.recycle() }
        }
        val xref = o.count
        require(xref < 10_000_000_000L)
        text("xref\n0 ${offsets.size}\n0000000000 65535 f \n")
        for (i in 1 until offsets.size) text(offsets[i].toString().padStart(10, '0') + " 00000 n \n")
        text("trailer\n<< /Size ${offsets.size} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        o.flush()
    }

    private class Pages(private val files: List<File>) : AutoCloseable {
        val count: Int
        private val counts: List<Int> = files.map { Reader(it).use { r -> r.count.also { n -> require(n > 0) } } }
        private var current = -1
        private var reader: Reader? = null
        init { count = counts.fold(0) { sum, n -> Math.addExact(sum, n) }; require(count > 0) }
        fun render(choice: PageChoice, width: Int, rotate: Int, annotation: String, marks: List<Stroke>): Bitmap {
            var page = choice.index
            val file = counts.indexOfFirst { n -> if (page < n) true else { page -= n; false } }
            require(file >= 0 && choice.index >= 0)
            if (current != file) {
                reader?.close(); reader = null
                reader = Reader(files[file]); current = file
            }
            return checkNotNull(reader).page(page, width, (choice.rotation + rotate) % 360, annotation, marks)
        }
        override fun close() { reader?.close(); reader = null }
    }

    enum class Operation { COPY, SPLIT, IMAGES, SMALL_COPY, PHOTOS, TEXT, REMOVE_PASSWORD }

    @androidx.annotation.RequiresApi(35)
    private fun removeKnownPassword(source: File, dest: File, password: String) {
        require(password.isNotEmpty() && password.length <= 256)
        val input = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try {
            PdfRenderer(input, android.graphics.pdf.LoadParams.Builder().setPassword(password).build())
        } catch (e: Throwable) { input.close(); throw e }
        val pages = renderer.use { pdf ->
            val count = pdf.pageCount
            require(count > 0)
            val output = ParcelFileDescriptor.open(dest, ParcelFileDescriptor.MODE_CREATE or
                ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_TRUNCATE)
            try { pdf.write(output, true) } finally { output.close() }
            count
        }
        // Reject an output that still requires a password or lost its pages.
        Reader(dest).use { require(it.count == pages) }
    }
    data class Options(val operation: Operation, val order: String = "", val rotate: Int = 0,
                       val paper: Paper = A4, val quality: Int = 85, val annotation: String = "",
                       val text: String = "", val marks: List<PageMarks> = emptyList())

    /** The visual note/mark tools retain their explicit raster path; ordinary page edits preserve content. */
    fun preservesPageContent(options: Options): Boolean =
        options.operation in listOf(Operation.COPY, Operation.SPLIT) && options.annotation.isBlank() && options.marks.isEmpty()

    fun multiOutput(operation: Operation): Boolean = operation == Operation.SPLIT || operation == Operation.IMAGES

    /** Produce exactly one staged PDF, or an intentional split/image export folder.
     * Selected provider URIs need a bounded seekable spool; ordinary source files are read in place.
     * Only a fully written output is committed. No source is truncated early.
     */
    suspend fun save(context: Context, sources: List<File>, uris: List<Uri>, destination: File,
                     replace: Boolean, options: Options, knownPassword: String = ""): File {
        require(sources.size + uris.size <= MAX_PAGES)
        require(options.quality in 40..95 && options.rotate in listOf(0, 90, 180, 270))
        val operationContext = coroutineContext
        val canceled = Runnable { operationContext.ensureActive() }
        var privateWork: File? = null
        try {
            PdfSave.begin(destination, replace, multiOutput(options.operation), canceled).use { transaction ->
                val staged = transaction.staging()
                val inputs = if (uris.isEmpty()) emptyList() else {
                    val folder = File(context.cacheDir, "pdfwork-${UUID.randomUUID()}").apply { check(mkdir()) }
                    privateWork = folder
                    copyInputs(context, uris, folder)
                }
                val files = sources + inputs
                require(files.all { it.isFile && it.length() in 1..MAX_INPUT_BYTES })
                require(files.sumOf { it.length() } <= MAX_TOTAL_INPUT_BYTES)
                require(options.marks.map { it.page }.distinct().size == options.marks.size)
                options.marks.forEach { require(it.page >= 0); validateStrokes(it.strokes) }
                require(options.marks.sumOf { m -> m.strokes.sumOf { it.points.size } } <= MAX_POINTS)
                when (options.operation) {
                    Operation.REMOVE_PASSWORD -> {
                        require(android.os.Build.VERSION.SDK_INT >= 35 && files.size == 1)
                        removeKnownPassword(files.single(), staged, knownPassword)
                    }
                    Operation.TEXT -> FileOutputStream(staged).use {
                        textPdf(it, options.text, options.paper)
                    }
                    Operation.PHOTOS -> {
                        require(files.isNotEmpty())
                        val width = if (options.quality < 70) 1000 else 2000
                        FileOutputStream(staged).use {
                            rasterPdf(it, files.size, options.quality, options.paper) { i -> image(files[i], width) }
                        }
                    }
                    else -> {
                        require(files.isNotEmpty())
                        if (preservesPageContent(options)) {
                            PdfVector.edit(context, files, staged, options)
                        } else Pages(files).use { p ->
                            val selected = parseOrder(options.order, p.count)
                            val small = options.operation == Operation.SMALL_COPY
                            val width = if (small) 850 else if (options.quality < 70) 1150 else 2000
                            suspend fun bitmap(i: Int): Bitmap {
                                coroutineContext.ensureActive()
                                return p.render(selected[i], width, options.rotate, options.annotation,
                                    options.marks.firstOrNull { it.page == selected[i].index }?.strokes.orEmpty())
                            }
                            when (options.operation) {
                                Operation.SPLIT -> selected.indices.forEach { i ->
                                    coroutineContext.ensureActive()
                                    FileOutputStream(File(staged, "page-${i + 1}.pdf")).use {
                                        rasterPdf(it, 1, options.quality) { bitmap(i) }
                                    }
                                }
                                Operation.IMAGES -> selected.indices.forEach { i ->
                                    coroutineContext.ensureActive()
                                    val b = bitmap(i)
                                    try {
                                        FileOutputStream(File(staged, "page-${i + 1}.jpg")).use {
                                            require(b.compress(Bitmap.CompressFormat.JPEG, options.quality, it))
                                        }
                                    } finally { b.recycle() }
                                }
                                else -> FileOutputStream(staged).use {
                                    rasterPdf(it, selected.size, if (small) min(options.quality, 65) else options.quality) { i -> bitmap(i) }
                                }
                            }
                        }
                    }
                }
                return transaction.commit(canceled)
            }
        } finally { privateWork?.deleteRecursively() }
    }

    internal suspend fun textPdf(out: OutputStream, text: String, paper: Paper) {
        require(text.isNotBlank() && text.length <= MAX_TEXT)
        val margin = 36
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; textSize = 13f }
        val width = paper.width - 2 * margin
        val availableHeight = paper.height - 2 * margin
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(true).build()
        val document = PdfDocument()
        try {
            var line = 0
            var pageNumber = 0
            while (line < layout.lineCount) {
                coroutineContext.ensureActive()
                require(++pageNumber <= MAX_PAGES)
                val top = layout.getLineTop(line)
                var end = line + 1
                while (end < layout.lineCount && layout.getLineBottom(end) - top <= availableHeight) end++
                val bottom = layout.getLineBottom(end - 1)
                val p = document.startPage(PdfDocument.PageInfo.Builder(paper.width, paper.height, pageNumber).create())
                try {
                    p.canvas.save()
                    p.canvas.clipRect(margin, margin, margin + width, margin + min(availableHeight, bottom - top))
                    p.canvas.translate(margin.toFloat(), (margin - top).toFloat())
                    layout.draw(p.canvas)
                    p.canvas.restore()
                } finally { document.finishPage(p) }
                line = end
            }
            document.writeTo(out)
        } finally { document.close() }
    }
}
