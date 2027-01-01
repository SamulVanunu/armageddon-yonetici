package com.armageddon.yonetici

import com.armageddon.yonetici.data.ReleaseHistory
import com.armageddon.yonetici.data.ApkReport
import org.junit.Assert.*
import org.junit.Test

class ReleaseHistoryTest {
    @Test fun notesTrackInstalledTestVersion() {
        assertEquals(listOf(13, 12, 11), ReleaseHistory.entries(true, 13).map { it.code })
        assertEquals(listOf(12, 11), ReleaseHistory.entries(true, 12).map { it.code })
        assertEquals(listOf(11), ReleaseHistory.entries(true, 11).map { it.code })
        assertEquals(listOf(10, 9, 7, 6, 5), ReleaseHistory.entries(false, 10).map { it.code })
        assertEquals(listOf(9, 7, 6, 5), ReleaseHistory.entries(false, 9).map { it.code })
        assertEquals(listOf(10, 9, 7, 6, 5), ReleaseHistory.entries(false, 13).map { it.code })
        assertTrue(ReleaseHistory.entries(true, 10).isEmpty())
    }

    @Test fun whatsNewOncePerKnownReleaseAndNeverDowngrade() {
        assertTrue(ReleaseHistory.shouldShow(true, 12, 11))
        assertTrue(ReleaseHistory.shouldShow(true, 12, 0))
        assertFalse(ReleaseHistory.shouldShow(true, 12, 12))
        assertFalse(ReleaseHistory.shouldShow(true, 11, 12))
        assertFalse(ReleaseHistory.shouldShow(false, 12, 0))
        assertTrue(ReleaseHistory.shouldShow(false, 10, 9))
        assertFalse(ReleaseHistory.shouldShow(false, 10, 10))
        assertFalse(ReleaseHistory.shouldShow(false, 9, 10))
        assertTrue(ReleaseHistory.shouldShow(true, 13, 12))
        assertFalse(ReleaseHistory.shouldShow(true, 13, 13))
        assertFalse(ReleaseHistory.shouldShow(true, 14, 13))
    }

    @Test fun reportUrlOnlyAcceptsFingerprintNotFileOrArbitraryAddress() {
        val hash = "ABCDEF0123456789".repeat(4)
        assertEquals("https://www.virustotal.com/gui/file/${hash.lowercase()}/detection", ApkReport.reportUrl(hash))
        for (invalid in listOf("bad", "https://example.org/", "${"a".repeat(64)}/evil", "/sdcard/app.apk", "z".repeat(64))) {
            assertNull(ApkReport.reportUrl(invalid))
        }
    }
}
