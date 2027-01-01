package com.armageddon.yonetici.data

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFCloneUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.Writer
import kotlin.coroutines.coroutineContext

/** Local, non-rendering page-content editor and bounded text search. No actions, attachments,
 * annotations, links, forms or catalog metadata are imported. Never silently rasterize. */
internal object PdfVector {
    private const val MAX_INPUT = 120_000_000L
    private const val MAX_SCRATCH = 256_000_000L
    private const val MAX_OBJECTS = 100_000
    private const val MAX_SOURCE_PAGES = 5000
    const val SEARCH_PAGES = 500
    private const val PAGE_CHARS = 100_000
    private const val TOTAL_CHARS = 2_000_000
    const val QUERY_LENGTH = 120
    class UnsupportedDocument : IOException("Encrypted, signed, interactive or unsupported document")
    class Limit : IOException("PDF processing limit reached")

    private fun memory(context: Context) = MemoryUsageSetting.setupTempFileOnly(MAX_SCRATCH).setTempDir(context.cacheDir)
    private fun initialize(context: Context) { PDFBoxResourceLoader.init(context.applicationContext) }
    private fun load(context: Context, source: File): PDDocument {
        require(source.isFile && source.length() in 1..MAX_INPUT)
        val d = try { PDDocument.load(source, memory(context)) } catch (_: InvalidPasswordException) { throw UnsupportedDocument() }
        try {
            if (d.isEncrypted || !d.currentAccessPermission.canExtractContent()) throw UnsupportedDocument()
            if (d.numberOfPages !in 1..MAX_SOURCE_PAGES || d.document.objects.size > MAX_OBJECTS) throw Limit()
            return d
        } catch (e: Throwable) { d.close(); throw e }
    }
    private fun editable(d: PDDocument) {
        if (!d.currentAccessPermission.canAssembleDocument() || d.signatureDictionaries.isNotEmpty() ||
            d.documentCatalog.acroForm != null || d.documentCatalog.ocProperties != null) throw UnsupportedDocument()
    }

    /** New catalog with explicit page boxes, inherited fonts/resources and raw streams cloned
     * into its scratch store; no decoded images or PDFRenderer/JPEG are involved. */
    private fun copyPage(page: PDPage, dest: PDDocument, clone: PDFCloneUtility, rotate: Int) {
        val out = PDPage(PDRectangle(page.mediaBox.cosArray))
        out.cropBox = PDRectangle(page.cropBox.cosArray)
        out.bleedBox = PDRectangle(page.bleedBox.cosArray)
        out.trimBox = PDRectangle(page.trimBox.cosArray)
        out.artBox = PDRectangle(page.artBox.cosArray)
        out.rotation = ((page.rotation + rotate) % 360 + 360) % 360
        out.userUnit = page.userUnit
        // Copy the page's content streams and resources (including inherited resources), and
        // its transparency group. Exclude /Annots, /AA, /Metadata, /Parent and catalog actions.
        for (key in listOf(COSName.CONTENTS, COSName.GROUP)) {
            page.cosObject.getDictionaryObject(key)?.let { out.cosObject.setItem(key, clone.cloneForNewDocument(it)) }
        }
        page.resources?.let { out.cosObject.setItem(COSName.RESOURCES, clone.cloneForNewDocument(it)) }
        dest.addPage(out)
    }

    suspend fun edit(context: Context, files: List<File>, output: File, options: PdfWork.Options) {
        initialize(context)
        require(files.isNotEmpty() && files.size <= 24)
        val job = coroutineContext
        val deadline = System.nanoTime() + 120_000_000_000L
        fun check() { job.ensureActive(); if (System.nanoTime() > deadline) throw Limit() }
        val counts = files.map { f -> check(); load(context, f).use { editable(it); it.numberOfPages } }
        val all = counts.fold(0) { sum, n -> Math.addExact(sum, n) }
        val selected = PdfWork.parseOrder(options.order, all)
        var source: PDDocument? = null
        var sourceIndex = -1
        var cloner: PDFCloneUtility? = null
        fun append(dest: PDDocument, choice: PdfWork.PageChoice) {
            check()
            var index = choice.index
            val f = counts.indexOfFirst { n -> if (index < n) true else { index -= n; false } }
            require(f >= 0)
            if (sourceIndex != f || source == null) {
                source?.close(); source = null; cloner = null
                source = load(context, files[f])
                editable(checkNotNull(source))
                sourceIndex = f
            }
            val clone = cloner?.takeIf { it.destination === dest } ?: PDFCloneUtility(dest).also { cloner = it }
            try { copyPage(checkNotNull(source).getPage(index), dest, clone, (choice.rotation + options.rotate) % 360) }
            catch (_: StackOverflowError) { throw Limit() }
            check()
        }
        var written = 0L
        fun write(target: File, choices: List<PdfWork.PageChoice>) {
            PDDocument(memory(context)).use { d ->
                choices.forEach { append(d, it) }
                check()
                target.outputStream().use { raw ->
                    d.save(object : OutputStream() {
                        private fun reserve(n: Int) { check(); written += n; if (written > MAX_SCRATCH) throw Limit() }
                        override fun write(b: Int) { reserve(1); raw.write(b) }
                        override fun write(b: ByteArray, off: Int, len: Int) { reserve(len); raw.write(b, off, len) }
                        override fun flush() = raw.flush()
                    })
                }
                check()
            }
            cloner = null
            if (target.length() !in 1..MAX_SCRATCH) throw Limit()
            load(context, target).use { require(it.numberOfPages == choices.size) }
        }
        try {
            if (options.operation == PdfWork.Operation.SPLIT) selected.forEachIndexed { i, page ->
                write(File(output, "page-${i + 1}.pdf"), listOf(page))
            } else write(output, selected)
        } finally { source?.close() }
    }

    data class SearchResult(val pages: List<Int>, val scanned: Int, val total: Int, val hasText: Boolean) {
        val complete get() = scanned == total
    }

    /** Match real extracted text, including wrapped lines, case-insensitively. Results are page
     * indices only, never cached, logged or transmitted. Partial results are explicitly marked. */
    suspend fun search(context: Context, file: File, input: String): SearchResult {
        initialize(context)
        val query = input.trim().replace(Regex("\\s+"), " ")
        require(query.isNotEmpty() && query.length <= QUERY_LENGTH)
        val job = coroutineContext
        val deadline = System.nanoTime() + 30_000_000_000L
        val hits = mutableListOf<Int>()
        var scanned = 0; var totalChars = 0; var hasText = false
        fun check() { job.ensureActive(); if (System.nanoTime() > deadline) throw Limit() }
        return load(context, file).use { doc ->
            val total = doc.numberOfPages
            try {
                for (page in 1..minOf(total, SEARCH_PAGES)) {
                    check()
                    var glyphs = 0
                    val text = StringBuilder()
                    val stripper = object : PDFTextStripper() {
                        override fun processTextPosition(position: TextPosition) {
                            check(); if (++glyphs > PAGE_CHARS) throw Limit()
                            super.processTextPosition(position)
                        }
                    }.apply { startPage = page; endPage = page; sortByPosition = true }
                    stripper.writeText(doc, object : Writer() {
                        override fun write(cbuf: CharArray, off: Int, len: Int) {
                            check(); if (text.length + len > PAGE_CHARS || totalChars + text.length + len > TOTAL_CHARS) throw Limit()
                            text.append(cbuf, off, len)
                        }
                        override fun flush() = Unit
                        override fun close() = Unit
                    })
                    totalChars += text.length
                    val normalized = text.toString().replace(Regex("\\s+"), " ").trim()
                    if (normalized.isNotEmpty()) hasText = true
                    if (normalized.contains(query, ignoreCase = true)) hits += page - 1
                    scanned = page
                }
            } catch (_: Limit) { /* return only fully scanned pages */ }
            catch (_: StackOverflowError) { throw Limit() }
            SearchResult(hits, scanned, total, hasText)
        }
    }
}
