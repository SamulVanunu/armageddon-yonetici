package com.armageddon.yonetici

import android.content.Context
import com.armageddon.yonetici.data.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class)
class OperationHistoryTest {
    @Test fun recordsStatusNeverPathsAndClearsPersistedData() {
        val app = RuntimeEnvironment.getApplication()
        var time = 2000000000000L
        val history = OperationHistory(app) { time }
        history.clear()
        history.append(HistoryKind.COPY, HistoryStatus.COMPLETED)
        time++
        history.append(HistoryKind.DELETE, HistoryStatus.FAILED)
        val other = OperationHistory(app) { time }
        assertEquals(listOf(HistoryStatus.FAILED, HistoryStatus.COMPLETED), other.entries.value.map { it.status })
        val raw = app.getSharedPreferences("local_operation_history", Context.MODE_PRIVATE).getString("entries", "")!!
        assertFalse(raw.contains("/")); assertFalse(raw.contains("path")); assertFalse(raw.contains("filename"))
        other.clear()
        assertTrue(OperationHistory(app) { time }.entries.value.isEmpty())
    }

    @Test fun capsEntriesAndExpiresOldRecords() {
        val app = RuntimeEnvironment.getApplication()
        var time = 2000000000000L
        val history = OperationHistory(app) { time }
        history.clear()
        repeat(160) { history.append(HistoryKind.MOVE, HistoryStatus.CANCELLED); time++ }
        assertEquals(150, history.entries.value.size)
        time += 31L * 24 * 60 * 60 * 1000
        history.refresh()
        assertTrue(history.entries.value.isEmpty())
    }
}
