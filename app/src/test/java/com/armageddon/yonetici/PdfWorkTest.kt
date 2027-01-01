package com.armageddon.yonetici

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import com.armageddon.yonetici.data.PdfWork
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PdfWorkTest {
    @Test fun blankFrameworkRenderingRetriesExplicitTransformAndNeverGuessesContent() {
        val b = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        try {
            var attempted = 0
            PdfWork.drawWithFallback(b, {}, { attempted++; b.setPixel(12, 10, Color.BLACK) })
            assertEquals(1, attempted)
            assertFalse(PdfWork.looksBlank(b))
            PdfWork.drawWithFallback(b, { b.setPixel(1, 1, Color.BLUE) }, { attempted++ })
            assertEquals(1, attempted)
            assertFalse(PdfWork.looksBlank(b))
            PdfWork.drawWithFallback(b, {}, { throw IllegalStateException("secondary failed") })
            assertTrue(PdfWork.looksBlank(b))
            PdfWork.drawWithFallback(b, { throw IllegalStateException("primary failed") }, { b.setPixel(0, 0, Color.RED) })
            assertFalse(PdfWork.looksBlank(b))
            assertTrue(runCatching {
                PdfWork.drawWithFallback(b, { error("primary") }, { error("secondary") })
            }.isFailure)
        } finally { b.recycle() }
    }

    @Test fun pinchRenderingUsesBoundedResolutionTiers() {
        assertEquals(1000, PdfWork.previewWidth(1000, 1f))
        assertEquals(1000, PdfWork.previewWidth(1000, 1.4f))
        assertEquals(2000, PdfWork.previewWidth(1000, 2f))
        assertEquals(2600, PdfWork.previewWidth(1000, 4f))
        assertEquals(2600, PdfWork.previewWidth(Int.MAX_VALUE, 4f))
    }

    @Test fun orderedPagesSupportExtractionRemovalReorderAndRotation() {
        assertEquals(listOf(PdfWork.PageChoice(2), PdfWork.PageChoice(0), PdfWork.PageChoice(1, 90),
            PdfWork.PageChoice(3, 180), PdfWork.PageChoice(4, 180)),
            PdfWork.parseOrder("3,1,2:90,4-5:180", 6))
        assertEquals(listOf(0, 1), PdfWork.parseOrder("", 2).map { it.index })
        listOf("0", "4", "1-3,", "3-1", "2:45", "2:", "1--2", "1-101").forEach {
            assertTrue("Invalid range accepted: $it", runCatching { PdfWork.parseOrder(it, 3) }.isFailure)
        }
        assertTrue(runCatching { PdfWork.parseOrder("", 101) }.isFailure)
        assertTrue(runCatching { PdfWork.parseOrder("1-100,1", 100) }.isFailure)
    }

    @Test fun extremeBitmapDimensionsStayBounded() {
        for ((w, h) in listOf(595 to 842, 100_000 to 1, 1 to 100_000, Int.MAX_VALUE to Int.MAX_VALUE)) {
            val (x, y) = PdfWork.bitmapSize(w, h, 2600)
            assertTrue(x in 1..2800 && y in 1..2800)
            assertTrue(x.toLong() * y <= PdfWork.MAX_PIXELS)
        }
    }

    @Test fun generatedPdfContainsBothJpegPagesAndValidCrossReferences() = runBlocking {
        val out = ByteArrayOutputStream()
        PdfWork.rasterPdf(out, 2, 95, PdfWork.A4) { i ->
            Bitmap.createBitmap(90, 60, Bitmap.Config.ARGB_8888).apply {
                eraseColor(if (i == 0) Color.RED else Color.BLUE)
            }
        }
        val bytes = out.toByteArray()
        // ISO-8859-1 maps byte offsets 1:1 even in binary JPEG streams.
        val pdf = String(bytes, Charsets.ISO_8859_1)
        assertTrue(pdf.startsWith("%PDF-1.4"))
        assertTrue(pdf.contains("/Count 2"))
        assertTrue(pdf.endsWith("%%EOF\n"))
        val xref = Regex("startxref\\n(\\d+)").find(pdf)!!.groupValues[1].toInt()
        assertEquals("xref", pdf.substring(xref, xref + 4))
        val lines = pdf.substring(xref).lines()
        assertEquals("0 9", lines[1])
        for (i in 1..8) {
            val pos = lines[i + 2].substring(0, 10).toInt()
            assertTrue(pdf.startsWith("$i 0 obj", pos))
        }
        val images = Regex("/Filter /DCTDecode /Length (\\d+) >>\\nstream\\n").findAll(pdf).toList()
        assertEquals(2, images.size)
        images.forEachIndexed { i, match ->
            val start = match.range.last + 1
            val length = match.groupValues[1].toInt()
            val b = BitmapFactory.decodeByteArray(bytes, start, length)
            assertNotNull(b)
            assertEquals(90, b.width)
            assertEquals(60, b.height)
            val color = b.getPixel(40, 30)
            assertTrue(if (i == 0) Color.red(color) > 200 && Color.blue(color) < 30
                       else Color.blue(color) > 200 && Color.red(color) < 30)
            b.recycle()
            assertTrue(pdf.startsWith("\nendstream", start + length))
        }
    }

    @Test fun boundedVisualMarkDrawsAtNormalizedCoordinates() {
        val b = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        try {
            b.eraseColor(Color.WHITE)
            PdfWork.drawMarks(b, listOf(PdfWork.Stroke(PdfWork.MarkKind.PEN,
                listOf(PdfWork.MarkPoint(.1f,.5f), PdfWork.MarkPoint(.9f,.5f)))))
            assertTrue(Color.red(b.getPixel(50, 50)) < 180)
            assertEquals(Color.WHITE, b.getPixel(5, 5))
            assertTrue(runCatching { PdfWork.validateStrokes(listOf(PdfWork.Stroke(PdfWork.MarkKind.PEN,
                listOf(PdfWork.MarkPoint(Float.NaN, .5f))))) }.isFailure)
        } finally { b.recycle() }
    }

    @Test fun photoToPdfWritesOneNamedFileAndUpdatesSameWorkingOutput() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val root = java.nio.file.Files.createTempDirectory("pdf-save-output-test").toFile()
        try {
            val source = File(root, "image.png")
            val bitmap = Bitmap.createBitmap(60, 40, Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.BLUE)
                source.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            } finally { bitmap.recycle() }
            val original = source.readBytes()
            val output = File(root, "edited.pdf")
            val first = PdfWork.save(context, listOf(source), emptyList(), output, false,
                PdfWork.Options(PdfWork.Operation.PHOTOS))
            assertEquals(output, first)
            assertTrue(output.readBytes().copyOfRange(0, 8).toString(Charsets.US_ASCII).startsWith("%PDF-"))
            val second = PdfWork.save(context, listOf(source), emptyList(), output, true,
                PdfWork.Options(PdfWork.Operation.PHOTOS, quality = 65))
            assertEquals(first, second)
            assertArrayEquals(original, source.readBytes())
            assertEquals(listOf("edited.pdf", "image.png"), root.list()!!.sorted())
        } finally { root.deleteRecursively() }
    }

    @Test fun failureDoesNotOverwriteOrExposePartialOutput() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val root = java.nio.file.Files.createTempDirectory("pdfwork-test").toFile()
        try {
            val bad = File(root, "keep.jpg").apply { writeText("not a jpeg") }
            val before = bad.readBytes()
            val result = runCatching {
                PdfWork.save(context, listOf(bad), emptyList(), File(root, "output.pdf"), false, PdfWork.Options(PdfWork.Operation.PHOTOS))
            }
            assertTrue(result.isFailure)
            assertArrayEquals(before, bad.readBytes())
            assertEquals(listOf("keep.jpg"), root.list()!!.sorted())
        } finally { root.deleteRecursively() }
    }
}
