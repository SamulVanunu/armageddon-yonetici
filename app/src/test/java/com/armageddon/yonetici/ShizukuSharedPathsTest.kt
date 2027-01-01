package com.armageddon.yonetici

import com.armageddon.yonetici.shizuku.SharedPaths
import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class ShizukuSharedPathsTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun permitsOnlySharedAndroidRoots() {
        listOf("Android/data", "Android/data/com.example/files/image.png", "Android/obb").forEach { assertTrue(SharedPaths.valid(it)) }
        listOf("/data/user/0", "/storage/emulated/0/Android/data", "Android/data2", "Android/data/../media",
            "Android/data//a", "Android/data/.", "Android/obb/", "Android/data/\u0000").forEach { assertFalse(SharedPaths.valid(it)) }
    }

    @Test fun validPathStaysWithinSelectedStorage() {
        val root = temporary.newFolder()
        assertEquals(root.resolve("Android/data/a").canonicalFile, SharedPaths.resolve(root, "Android/data/a"))
    }

    @Test fun symbolicLinkOutsideSelectedFolderIsRejected() {
        val root = temporary.newFolder()
        val outside = temporary.newFolder()
        val data = root.resolve("Android/data").apply { mkdirs() }
        Files.createSymbolicLink(data.resolve("escape").toPath(), outside.toPath())
        assertTrue(runCatching { SharedPaths.resolve(root, "Android/data/escape") }.isFailure)
    }
}
