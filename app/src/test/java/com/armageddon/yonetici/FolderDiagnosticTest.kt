package com.armageddon.yonetici

import com.armageddon.yonetici.data.FolderDiagnostic
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FolderDiagnosticTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun emptyDirectory() {
        val f = temp.newFolder()
        assertEquals("empty", FolderDiagnostic.directStatus(f))
        assertEquals("empty", FolderDiagnostic.streamStatus(f))
    }

    @Test fun nonemptyDirectory() {
        val f = temp.newFolder()
        File(f, "fixture.txt").writeText("sample")
        assertEquals("visible", FolderDiagnostic.directStatus(f))
        assertEquals("visible", FolderDiagnostic.streamStatus(f))
    }

    @Test fun missingDirectory() {
        val f = File(temp.root, "not-present")
        assertEquals("unavailable", FolderDiagnostic.directStatus(f))
        assertEquals("missing", FolderDiagnostic.streamStatus(f))
    }
}
