package com.armageddon.yonetici

import com.armageddon.yonetici.ui.PdfOrderModel
import org.junit.Assert.*
import org.junit.Test

class PdfPageOrderModelTest {
    @Test fun dragAndButtonsShareMoveSemantics() {
        val start = PdfOrderModel.parse("", 4)
        assertEquals(2, PdfOrderModel.dragDelta(204f, 102f))
        assertEquals(-2, PdfOrderModel.dragDelta(-204f, 102f))
        assertEquals(0, PdfOrderModel.dragDelta(30f, 102f))
        val dragged = PdfOrderModel.move(start, start[0].id, PdfOrderModel.dragDelta(204f, 102f))
        val buttonMoved = PdfOrderModel.move(PdfOrderModel.move(start, start[0].id, 1), start[0].id, 1)
        assertEquals(dragged, buttonMoved)
        assertEquals("2,3,1,4", PdfOrderModel.serialize(dragged, 4))
        assertEquals(dragged, PdfOrderModel.move(dragged, dragged.last().id, 10000))
    }

    @Test fun duplicatesAndRotationAreIntentionalIndependentOccurrences() {
        val start = PdfOrderModel.parse("2:90,2,1", 3)
        val changed = PdfOrderModel.remove(start, start[1].id)
        assertEquals("2:90,1", PdfOrderModel.serialize(changed, 3))
        assertEquals("1,2:90", PdfOrderModel.serialize(PdfOrderModel.move(changed, changed[1].id, -1), 3))
    }

    @Test fun minimumOneAndInvalidPageSelection() {
        val item = PdfOrderModel.parse("1", 1000)
        assertEquals(item, PdfOrderModel.remove(item, item.single().id))
        assertTrue(runCatching { PdfOrderModel.parse("", 101) }.isFailure)
        assertTrue(runCatching { PdfOrderModel.parse("1-101", 101) }.isFailure)
        assertTrue(runCatching { PdfOrderModel.parse("200", 100) }.isFailure)
        assertTrue(runCatching { PdfOrderModel.serialize(emptyList(), 100) }.isFailure)
        assertEquals("200,127", PdfOrderModel.serialize(PdfOrderModel.parse("200,127", 1000), 1000))
    }
}
