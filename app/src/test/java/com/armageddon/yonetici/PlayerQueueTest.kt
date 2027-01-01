package com.armageddon.yonetici

import com.armageddon.yonetici.ui.preparePlayerQueue
import org.junit.Assert.*
import org.junit.Test

class PlayerQueueTest {
    @Test fun tapIsPreparedFirstAndOtherIndicesKeepTheirOrder() {
        val calls = mutableListOf<Pair<String, Boolean>>()
        val paths = List(5000) { "file-$it.mp4" }
        val queue = preparePlayerQueue(paths, 3888, true) { path, scan ->
            calls.add(path to scan)
            path
        }
        assertEquals(paths, queue)
        assertEquals(paths[3888] to true, calls.first())
        assertEquals(listOf(paths[3888]), calls.filter { it.second }.map { it.first })
        assertEquals(paths.size, calls.size)
    }

    @Test fun categoryAndSecureInputsHaveNoStartupScan() {
        val paths = listOf("a.mp4", "b.mp4", "c.mp4")
        val calls = mutableListOf<Pair<String, Boolean>>()
        val out = preparePlayerQueue(paths, 1, false) { path, scan ->
            calls.add(path to scan)
            path
        }
        assertEquals(paths, out)
        assertEquals("b.mp4" to false, calls.first())
        assertTrue(calls.none { it.second })
    }
}
