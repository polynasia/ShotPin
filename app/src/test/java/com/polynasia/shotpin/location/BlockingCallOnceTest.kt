package com.polynasia.shotpin.location

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class BlockingCallOnceTest {
    private val executor = Executors.newCachedThreadPool()
    private val pending = AtomicBoolean(false)

    @After
    fun tearDown() {
        executor.shutdownNow()
    }

    @Test
    fun aHungCallBlocksNoFurtherThreadsUntilItReturns() = runBlocking {
        val release = CountDownLatch(1)
        val firstRunning = CountDownLatch(1)
        val started = AtomicInteger()

        // Times out like a geocoder that does not answer while offline; its thread stays busy.
        val first = withTimeoutOrNull(100) {
            blockingCallOnce(pending, executor) {
                started.incrementAndGet()
                firstRunning.countDown()
                release.await()
                Result.success("late")
            }
        }
        assertNull(first)
        assertTrue(firstRunning.await(5, TimeUnit.SECONDS))

        // A retry meanwhile fails at once and starts no second thread.
        val retry = blockingCallOnce(pending, executor) {
            started.incrementAndGet()
            Result.success("never")
        }
        assertTrue(retry.isFailure)
        assertEquals(1, started.get())

        // Once the hung call returns, lookups work again.
        release.countDown()
        repeat(500) { if (pending.get()) Thread.sleep(10) }
        val next = blockingCallOnce(pending, executor) { Result.success("ok") }
        assertEquals("ok", next.getOrNull())
    }

}
