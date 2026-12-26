package io.github.lum1n0us2.dltwi

import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Each file gets its own progress slot. Callbacks run in order on the worker holding the lock. */
internal class TransferQueue(private val count: Int, private val limit: Int,
                             private val update: (Float, Int, Long) -> Unit) {
    init {
        require(count > 0 && limit in 1..3)
    }
    private val parts = FloatArray(count)
    private var finished = 0

    @Synchronized
    private fun tick(index: Int, bytes: Long, size: Long, done: Boolean = false) {
        if (done) {
            parts[index] = 1f
            finished++
        } else if (size > 0) {
            parts[index] = maxOf(parts[index], (bytes.toFloat() / size).coerceIn(0f, 1f))
        }
        if (finished < count) update(parts.sum() / count, finished + 1, if (size > 0) 0L else bytes)
    }

    fun run(cancelled: () -> Boolean, save: (Int, (Long, Long) -> Unit) -> Unit): Int {
        fun transfer(i: Int): Boolean {
            if (cancelled()) return false
            return try {
                save(i) { bytes, size -> tick(i, bytes, size) }
                true
            } catch (_: Exception) {
                // One unavailable attachment must not discard the rest of the post.
                false
            } finally {
                if (!cancelled()) tick(i, 1, 1, true)
            }
        }
        val threads = minOf(limit, count)
        if (threads == 1) return parts.indices.count(::transfer)
        val pool = Executors.newFixedThreadPool(threads)
        return try {
            pool.invokeAll(parts.indices.map { i -> Callable { transfer(i) } }).count { it.get() }
        } finally {
            pool.shutdownNow()
        }
    }
}
