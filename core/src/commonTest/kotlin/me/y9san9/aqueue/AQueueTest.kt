package me.y9san9.aqueue

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AQueueTest {
    @Test
    fun switchingDispatcherSchedulesBlockOnce() = runTest {
        val target = StandardTestDispatcher(testScheduler)
        var dispatches = 0
        val dispatcher = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatches++
                target.dispatch(context, block)
            }
        }

        AQueue().execute(key = 1, context = dispatcher) {
            assertSame(dispatcher, currentCoroutineContext()[ContinuationInterceptor])
        }
        assertEquals(1, dispatches)
    }

    @Test
    fun differentKeysCanRunConcurrently() = runTest {
        val queue = AQueue()
        val release = CompletableDeferred<Unit>()

        queue.launch(this, key = 1) { release.await() }
        testScheduler.runCurrent()

        queue.launch(this, key = 2) { release.complete(Unit) }
        testScheduler.runCurrent()
        assertTrue(release.isCompleted)
    }

    @Test
    fun sameKeyRequestsRunInOrder() = checkOrder(cancelSecond = false)

    @Test
    fun cancellingAWaitingRequestPreservesOrder() = checkOrder(cancelSecond = true)

    private fun checkOrder(cancelSecond: Boolean) = runTest {
        val queue = AQueue()
        val release = CompletableDeferred<Unit>()
        val order = mutableListOf<Int>()

        queue.launch(this, key = 1) {
            release.await()
            order += 1
        }
        val second = queue.launch(this, key = 1) { order += 2 }
        queue.launch(this, key = 1) { order += 3 }
        testScheduler.runCurrent()

        if (cancelSecond) {
            second.cancel()
            testScheduler.runCurrent()
        }
        release.complete(Unit)
        testScheduler.runCurrent()

        assertEquals(if (cancelSecond) listOf(1, 3) else listOf(1, 2, 3), order)
    }
}
