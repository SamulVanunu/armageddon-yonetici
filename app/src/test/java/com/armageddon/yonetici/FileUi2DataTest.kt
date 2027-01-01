package com.armageddon.yonetici

import com.armageddon.yonetici.data.*
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.CancellationException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = App::class)
class FileUi2DataTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun categoryQueriesReturnValuesAndPropagateProviderErrors() = runBlocking {
        assertEquals(listOf("doc.pdf"), CategoryQueries.run(3000) { listOf("doc.pdf") })
        var failed = false
        try { CategoryQueries.run<Unit>(3000) { throw IOException("fixture error") } }
        catch (e: IOException) { failed = true }
        assertTrue(failed)
    }

    @Test fun stalledProviderCannotHoldCallerPastTimeout() = runBlocking {
        val release = CountDownLatch(1)
        val started = CountDownLatch(1)
        val ended = CountDownLatch(1)
        val begin = System.nanoTime()
        var timedOut = false
        try {
            CategoryQueries.run(600) {
                started.countDown()
                val limit = System.nanoTime() + TimeUnit.SECONDS.toNanos(4)
                try {
                    while (System.nanoTime() < limit) {
                        try { if (release.await(50, TimeUnit.MILLISECONDS)) break }
                        catch (_: InterruptedException) { /* deliberate uncooperative provider fixture */ }
                    }
                    emptyList<String>()
                } finally { ended.countDown() }
            }
        } catch (_: TimeoutCancellationException) {
            timedOut = true
        } finally {
            release.countDown()
        }
        assertEquals(0L, started.count)
        assertTrue(timedOut)
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin) < 3000)
        assertTrue(ended.await(2, TimeUnit.SECONDS))
        assertEquals("next", CategoryQueries.run(3000) { "next" })
    }

    @Test fun cancelledSingleAndSplitBackupNeverPublishPartialFiles() {
        val base = File(tmp.root, "base.apk").apply { writeBytes(ByteArray(1024 * 1024) { 42 }) }
        val split = File(tmp.root, "split.apk").apply { writeBytes(ByteArray(512 * 1024) { 7 }) }
        for (splitFiles in listOf(emptyList(), listOf(split.path))) {
            val dir = tmp.newFolder()
            val app = AppInfo("fixture.pkg", "Fixture", "1.0", base.path, splitFiles, base.length() + if (splitFiles.isNotEmpty()) split.length() else 0, false, false, 0L)
            val progress = Progress { if (it.done > 0) it.cancelled = true }.apply { total = app.apkSize }
            assertThrows(CancellationException::class.java) { Backup.save(app, dir, progress) }
            assertTrue(dir.listFiles().orEmpty().isEmpty())
            assertTrue(base.exists()); assertTrue(split.exists())
        }
    }
}
