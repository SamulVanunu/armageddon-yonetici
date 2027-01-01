package com.armageddon.yonetici

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.armageddon.yonetici.data.PdfWork
import com.armageddon.yonetici.ui.ArmageddonTheme
import com.armageddon.yonetici.ui.PdfNotice
import com.armageddon.yonetici.ui.PdfPageError
import com.armageddon.yonetici.ui.PdfReaderToolbar
import com.armageddon.yonetici.ui.PdfToolCatalog
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "tr-w393dp-h851dp-xhdpi", application = App::class)
class PdfModernUiTest {
    @get:Rule val rule = createComposeRule()
    private fun label(id: Int) = RuntimeEnvironment.getApplication().getString(id)

    @Test fun compactToolbarNavigatesLargeDocumentAndZooms() {
        var action = ""
        rule.setContent {
            ArmageddonTheme(true) {
                PdfReaderToolbar(1, 294, 1f, false, { action = "previous" }, { action = "next" },
                    { action = "goto" }, { action = "out" }, { action = "in" }, { action = "reset" }, { action = "draw" })
            }
        }
        rule.onNodeWithText("2 / 294").performClick()
        rule.runOnIdle { assertEquals("goto", action) }
        rule.onNodeWithContentDescription(label(R.string.next)).performClick()
        rule.runOnIdle { assertEquals("next", action) }
        rule.onNodeWithContentDescription(label(R.string.pdf_zoom_in)).performClick()
        rule.runOnIdle { assertEquals("in", action) }
        rule.onNodeWithContentDescription(label(R.string.pdf_draw)).assertDoesNotExist()
    }

    @Test fun cardsChooseAnOperationAndRespectPlatformGate() {
        var op: PdfWork.Operation? = null
        rule.setContent { ArmageddonTheme(true) { PdfToolCatalog(PdfWork.Operation.PHOTOS, true, false) { op = it } } }
        rule.onNodeWithText(label(R.string.pdf_tile_text)).performClick()
        rule.runOnIdle { assertEquals(PdfWork.Operation.TEXT, op) }
        rule.onNodeWithText(label(R.string.pdf_tile_unlock)).assertDoesNotExist()
    }

    @Test fun secureErrorOffersRetryButNeverExternalOpen() {
        var retry = 0
        rule.setContent {
            ArmageddonTheme(true) {
                Box(Modifier.fillMaxSize()) { PdfPageError(true, { retry++ }, { error("secure preview must not open externally") }) }
            }
        }
        rule.onNodeWithText(label(R.string.try_again)).performClick()
        rule.runOnIdle { assertEquals(1, retry) }
        rule.onNodeWithText(label(R.string.open_with)).assertDoesNotExist()
    }

    @Test fun blankNoticeOffersExplicitExternalOpenForOrdinaryFile() {
        var action = ""
        rule.setContent {
            ArmageddonTheme(true) {
                PdfNotice(label(R.string.pdf_blank_notice), { action = "retry" }, { action = "external" })
            }
        }
        rule.onNodeWithText(label(R.string.open_with)).performClick()
        rule.runOnIdle { assertEquals("external", action) }
    }
}
