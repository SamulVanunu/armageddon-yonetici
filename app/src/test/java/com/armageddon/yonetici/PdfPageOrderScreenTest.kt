package com.armageddon.yonetici

import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.armageddon.yonetici.ui.ArmageddonTheme
import com.armageddon.yonetici.ui.LocalTv
import com.armageddon.yonetici.ui.PdfOrderModel
import com.armageddon.yonetici.ui.PdfOrderRow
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
class PdfPageOrderScreenTest {
    @get:Rule val rule = createComposeRule()
    private fun label(id: Int, page: Int) = RuntimeEnvironment.getApplication().getString(id, page)

    @Test fun tvButtonsMoveSameOccurrenceAndBlockRemovingLastPage() {
        val items = mutableStateOf(PdfOrderModel.parse("", 3))
        val id = items.value[0].id
        rule.setContent {
            ArmageddonTheme(true) {
                CompositionLocalProvider(LocalTv provides true) {
                    val rows = items.value
                    val i = rows.indexOfFirst { it.id == id }
                    PdfOrderRow(Unit, { Bitmap.createBitmap(56, 84, Bitmap.Config.ARGB_8888) },
                        rows[i], i, rows.lastIndex,
                        { delta -> items.value = PdfOrderModel.move(rows, id, delta) },
                        { items.value = PdfOrderModel.remove(rows, id) })
                }
            }
        }
        rule.onNodeWithContentDescription(label(R.string.por_drag_page, 1)).assertDoesNotExist()
        rule.onNodeWithContentDescription(label(R.string.por_up, 1)).assertIsNotEnabled()
        rule.onNodeWithContentDescription(label(R.string.por_down, 1)).performClick()
        rule.runOnIdle { assertEquals("2,1,3", PdfOrderModel.serialize(items.value, 3)) }
        rule.onNodeWithContentDescription(label(R.string.por_up, 1)).performClick()
        rule.runOnIdle { assertEquals("1,2,3", PdfOrderModel.serialize(items.value, 3)); items.value = items.value.take(1) }
        rule.onNodeWithContentDescription(label(R.string.por_delete, 1)).assertIsNotEnabled()
    }
}
