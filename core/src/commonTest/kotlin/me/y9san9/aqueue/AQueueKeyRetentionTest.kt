package me.y9san9.aqueue

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.fail

class AQueueKeyRetentionTest {
    private val queue = AQueue()
    private val key = Key()

    @Test
    fun releasesKeyAfterCompletion() = runTest {
        queue.execute(key) {}
        assertKeyReleased()
    }

    @Test
    fun releasesKeyWhenCancelledBeforeStart() = runTest {
        val job = queue.launch(
            this,
            key = key,
            start = CoroutineStart.UNDISPATCHED,
            context = StandardTestDispatcher(testScheduler)
        ) { fail("Cancelled request started") }
        job.cancelAndJoin()

        assertKeyReleased()
    }

    @Test
    fun releasesKeyWhenLastWaiterIsCancelled() = runTest {
        val release = CompletableDeferred<Unit>()
        val first = queue.launch(this, key) { release.await() }
        val last = queue.launch(this, key) { fail("Cancelled request started") }
        testScheduler.runCurrent()

        last.cancelAndJoin()
        release.complete(Unit)
        first.join()

        assertKeyReleased()
    }

    private suspend fun assertKeyReleased() {
        // A lookup can call equals on either key if the original is still in the queue.
        val next = Key()
        queue.execute(next) {}
        assertFalse(key.compared || next.compared, "Queue retained the previous key")
    }

    private class Key {
        var compared = false

        override fun equals(other: Any?): Boolean {
            if (other !is Key) return false
            if (other !== this) compared = true
            return true
        }

        override fun hashCode(): Int = 0
    }
}
