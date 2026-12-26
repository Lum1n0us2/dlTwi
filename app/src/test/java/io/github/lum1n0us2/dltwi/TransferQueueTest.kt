package io.github.lum1n0us2.dltwi

import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class TransferQueueTest {
    @Test fun boundedParallelProgressAndIsolatedFailures() {
        val active = AtomicInteger()
        val pair = CountDownLatch(2)
        val updates = mutableListOf<Float>()
        val saved = TransferQueue(5, 2) { fraction, _, _ -> updates.add(fraction) }.run({ false }) { i, report ->
            try {
                assertTrue(active.incrementAndGet() <= 2)
                pair.countDown()
                assertTrue(pair.await(5, TimeUnit.SECONDS))
                report(10, 100)
                report(60, 100)
                if (i == 1) throw IOException()
                report(100, 100)
            } finally {
                active.decrementAndGet()
            }
        }
        assertEquals(4, saved)
        assertTrue(updates.isNotEmpty() && updates.all { it in 0f..1f })
        assertEquals(updates.sorted(), updates)
    }

    @Test fun noNewFilesAfterCancel() {
        val started = mutableListOf<Int>()
        val saved = TransferQueue(4, 1) { _, _, _ -> }.run({ started.size >= 2 }) { i, _ -> started.add(i) }
        assertEquals(2, saved)
        assertEquals(listOf(0, 1), started)
        assertEquals(0, TransferQueue(3, 3) { _, _, _ -> }.run({ true }) { _, _ -> fail() })
    }
}
