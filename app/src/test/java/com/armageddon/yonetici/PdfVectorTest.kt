package com.armageddon.yonetici

import com.armageddon.yonetici.data.PdfVector
import com.armageddon.yonetici.data.PdfWork
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PdfVectorTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private fun fixture(file: File, vararg labels: String, password: Boolean = false) {
        PDFBoxResourceLoader.init(context)
        PDDocument().use { doc ->
            labels.forEach { label ->
                val page = PDPage(PDRectangle.LETTER)
                doc.addPage(page)
                PDPageContentStream(doc, page).use { c ->
                    c.beginText(); c.setFont(PDType1Font.HELVETICA, 18f)
                    c.newLineAtOffset(40f, 700f); c.showText(label); c.endText()
                    c.addRect(40f, 600f, 100f, 40f); c.stroke()
                }
            }
            if (password) doc.protect(StandardProtectionPolicy("owner", "known", AccessPermission()).apply { encryptionKeyLength = 128 })
            doc.save(file)
        }
    }
    private suspend fun <T> inFolder(block: suspend (File) -> T): T {
        val folder = File(context.cacheDir, "pdf-vector-${System.nanoTime()}").apply { check(mkdir()) }
        return try { block(folder) } finally { folder.deleteRecursively() }
    }
    @Test fun realTextSearchMatchesOnlyPagesAndHandlesBlank() = runBlocking {
        inFolder { folder ->
            val pdf = File(folder, "source.pdf")
            fixture(pdf, "Alpha report", "Other page", "ALPHA summary")
            val found = PdfVector.search(context, pdf, "alpha")
            assertEquals(listOf(0, 2), found.pages); assertTrue(found.complete); assertTrue(found.hasText)
            assertTrue(PdfVector.search(context, pdf, "missing").pages.isEmpty())
            val blank = File(folder, "blank.pdf")
            PDDocument().use { d -> d.addPage(PDPage()); d.save(blank) }
            assertFalse(PdfVector.search(context, blank, "any").hasText)
        }
    }
    @Test fun contentEditMergesReordersDeletesRotatesAndRetainsVectorAndSelectableText() = runBlocking {
        inFolder { folder ->
            val a = File(folder, "a.pdf"); val b = File(folder, "b.pdf"); val output = File(folder, "edited.pdf")
            fixture(a, "First", "Removed", "Third"); fixture(b, "Fourth")
            val aBytes = a.readBytes(); val bBytes = b.readBytes()
            fun content(file: File, page: Int): ByteArray = PDDocument.load(file).use { d ->
                d.getPage(page).contents.use { it.readBytes() }
            }
            val expectedStreams = listOf(content(b, 0), content(a, 2), content(a, 0))
            val labels = listOf("Fourth", "Third", "First")
            PdfWork.save(context, listOf(a,b), emptyList(), output, false,
                PdfWork.Options(PdfWork.Operation.COPY, "4,3:90,1"))
            assertArrayEquals("First input stays unchanged", aBytes, a.readBytes())
            assertArrayEquals("Second input stays unchanged", bBytes, b.readBytes())
            assertEquals(setOf("a.pdf", "b.pdf", "edited.pdf"), folder.list()!!.toSet())
            PDDocument.load(output).use { d ->
                assertEquals(3, d.numberOfPages)
                assertEquals(listOf(0, 90, 0), d.pages.map { it.rotation })
                // PDFBox unsorted extraction may break a rotated word across line breaks
                // (e.g. "T\nhird"). The search engine deliberately sorts by position.
                // Assert exact page text, not indexOf inequalities that can pass missing text.
                val allText = PDFTextStripper().apply { sortByPosition = true }.getText(d)
                assertEquals("Exact document text and order", labels,
                    allText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList())
                assertFalse("Deleted page must not appear", allText.contains("Removed"))
                for ((index, page) in d.pages.withIndex()) {
                    val text = PDFTextStripper().apply {
                        sortByPosition = true; startPage = index + 1; endPage = index + 1
                    }.getText(d).trim()
                    assertEquals("Selectable text on output page ${index + 1}", labels[index], text)
                    val stream = page.contents.use { it.readBytes() }
                    assertArrayEquals("Content operators unchanged on output page ${index + 1}", expectedStreams[index], stream)
                    val operators = stream.toString(Charsets.US_ASCII)
                    assertTrue("Vector path retained", operators.contains(" re"))
                    assertTrue("Text operator retained", operators.contains("Tj"))
                    assertNotNull("Referenced font retained", page.resources.getFont(page.resources.fontNames.first()))
                    assertFalse("No raster replacement", page.resources.xObjectNames.iterator().hasNext())
                }
            }
            for ((index, label) in labels.withIndex()) {
                val search = PdfVector.search(context, output, label)
                assertTrue("Search completed for $label", search.complete)
                assertEquals("Search finds $label on the correct page", listOf(index), search.pages)
            }
            assertTrue("Deleted text cannot be searched", PdfVector.search(context, output, "Removed").pages.isEmpty())
        }
    }
    @Test fun splitAndPasswordFailureKeepOriginalAndCleanOutput() = runBlocking {
        inFolder { folder ->
            val a = File(folder, "a.pdf"); fixture(a, "First", "Second")
            val out = File(folder, "split")
            PdfWork.save(context, listOf(a), emptyList(), out, false, PdfWork.Options(PdfWork.Operation.SPLIT, "2,1"))
            assertEquals(listOf(0), PdfVector.search(context, File(out,"page-1.pdf"), "Second").pages)
            val secret = File(folder,"locked.pdf"); fixture(secret,"Protected", password = true)
            val original = secret.readBytes(); val target = File(folder,"invalid.pdf")
            assertTrue(runCatching { PdfVector.search(context, secret, "Protected") }.exceptionOrNull() is PdfVector.UnsupportedDocument)
            assertTrue(runCatching { PdfWork.save(context,listOf(secret), emptyList(),target,false,PdfWork.Options(PdfWork.Operation.COPY)) }.exceptionOrNull() is PdfVector.UnsupportedDocument)
            assertFalse(target.exists()); assertArrayEquals(original,secret.readBytes())
            assertFalse(folder.list()!!.any { it.contains(".tmp") })
        }
    }
}
