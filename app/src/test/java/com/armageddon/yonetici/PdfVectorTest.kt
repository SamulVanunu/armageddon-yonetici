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
            val bytes = a.readBytes()
            PdfWork.save(context, listOf(a,b), emptyList(), output, false,
                PdfWork.Options(PdfWork.Operation.COPY, "4,3:90,1"))
            assertArrayEquals(bytes, a.readBytes())
            assertEquals(setOf("a.pdf", "b.pdf", "edited.pdf"), folder.list()!!.toSet())
            PDDocument.load(output).use { d ->
                assertEquals(3, d.numberOfPages)
                assertEquals(90, d.getPage(1).rotation)
                val text = PDFTextStripper().getText(d)
                assertTrue(text.indexOf("Fourth") < text.indexOf("Third")); assertTrue(text.indexOf("Third") < text.indexOf("First"))
                assertFalse(text.contains("Removed"))
                for (p in d.pages) {
                    val operators = p.contents.use { it.readBytes().toString(Charsets.US_ASCII) }
                    assertTrue(operators.contains(" re")); assertTrue(operators.contains("Tj"))
                    assertNotNull(p.resources.getFont(p.resources.fontNames.first()))
                    assertFalse(p.resources.xObjectNames.iterator().hasNext())
                }
            }
            assertEquals(listOf(1), PdfVector.search(context, output, "Third").pages)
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
