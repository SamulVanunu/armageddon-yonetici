package com.armageddon.yonetici.data

import android.os.CancellationSignal
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.FutureTask
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

/**
 * MediaStore is a remote provider; a stuck binder/read cannot hold the Compose coroutine.
 * At most two actual queries and four queued requests are allowed. Cancellation is best effort
 * at the provider, but the UI timeout is independent of its cooperation.
 */
internal object CategoryQueries {
    private fun pool(size: Int, queue: Int, name: String) = ThreadPoolExecutor(
        size, size, 30L, TimeUnit.SECONDS, ArrayBlockingQueue<Runnable>(queue),
        { work -> Thread(work, name).apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    ).apply { allowCoreThreadTimeOut(true) }

    private val executor = pool(2, 4, "category-query")
    private val cancels = pool(1, 8, "category-query-cancel")

    suspend fun <T> run(timeoutMs: Long = 12_000L, block: (CancellationSignal) -> T): T = withTimeout(timeoutMs) {
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            val task = FutureTask<Unit> {
                val result = try {
                    signal.throwIfCanceled()
                    Result.success(block(signal))
                } catch (error: Throwable) {
                    Result.failure(error)
                }
                continuation.resumeWith(result)
            }
            continuation.invokeOnCancellation {
                task.cancel(true)
                executor.remove(task)
                // CancellationSignal can involve another binder call; never issue it on the UI thread.
                runCatching { cancels.execute { runCatching { signal.cancel() } } }
            }
            try { executor.execute(task) }
            catch (error: Exception) { continuation.resumeWithException(error) }
        }
    }
}
