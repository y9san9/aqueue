package me.y9san9.aqueue

import kotlinx.coroutines.*
import org.jetbrains.kotlinx.lincheck.Options
import org.jetbrains.kotlinx.lincheck.annotations.Operation
import org.jetbrains.kotlinx.lincheck.annotations.Param
import org.jetbrains.kotlinx.lincheck.annotations.Validate
import org.jetbrains.kotlinx.lincheck.check
import org.jetbrains.kotlinx.lincheck.paramgen.IntGen
import org.jetbrains.kotlinx.lincheck.strategy.managed.modelchecking.ModelCheckingOptions
import org.jetbrains.kotlinx.lincheck.strategy.stress.StressOptions
import java.util.Collections
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals

class AQueueLincheckTest {
    private val queue = AQueue()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val counters = IntArray(2)

    @Operation(cancellableOnSuspension = false)
    suspend fun increment(@Param(gen = IntGen::class, conf = "0:1") key: Int): Int =
        suspendCoroutine { continuation ->
            // Keep the queue's child jobs outside Lincheck's continuation interceptor.
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                continuation.resumeWith(runCatching { queue.execute(key) { ++counters[key] } })
            }
        }

    class SequentialCounters {
        private val counters = IntArray(2)

        suspend fun increment(key: Int): Int = ++counters[key]
    }

    @Test
    fun atomicIncrements() = checkCounters(ModelCheckingOptions().invocationsPerIteration(100))

    @Test
    fun atomicIncrementsStress() = checkCounters(StressOptions())

    private fun <O : Options<O, *>> checkCounters(options: O) {
        options.sequentialSpecification(SequentialCounters::class.java)
            .iterations(10)
            .threads(3)
            .actorsPerThread(2)
            .check(this::class)
    }
}

class AQueueCancellationLincheckTest {
    private val queue = AQueue()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val release = CompletableDeferred<Unit>()
    private val order = Collections.synchronizedList(mutableListOf<Int>())
    private lateinit var second: Job

    fun enqueue(id: Int) {
        val job = queue.launch(scope, key = 1, start = CoroutineStart.UNDISPATCHED) {
            if (id == 1) release.await()
            order += id
        }
        if (id == 2) second = job
    }

    fun cancelSecond() = second.cancel()

    fun releaseFirst() {
        release.complete(Unit)
    }

    @Validate
    fun checkOrder() = assertEquals(listOf(1, 3, 4), order)

    @Test
    fun cancelAfterEnqueue() = checkCancellation(modelChecking(), thirdQueued = true)

    @Test
    fun cancelAfterEnqueueStress() = checkCancellation(StressOptions(), thirdQueued = true)

    @Test
    fun cancelDuringEnqueue() = checkCancellation(modelChecking(), thirdQueued = false)

    @Test
    fun cancelDuringEnqueueStress() = checkCancellation(StressOptions(), thirdQueued = false)

    private fun modelChecking() = ModelCheckingOptions().invocationsPerIteration(500)

    private fun <O : Options<O, *>> checkCancellation(options: O, thirdQueued: Boolean) {
        options.iterations(0)
            .addCustomScenario {
                initial {
                    actor(::enqueue, 1)
                    actor(::enqueue, 2)
                    if (thirdQueued) actor(::enqueue, 3)
                }
                parallel {
                    thread {
                        if (!thirdQueued) actor(::enqueue, 3)
                        actor(::enqueue, 4)
                    }
                    thread { actor(::cancelSecond) }
                }
                post { actor(::releaseFirst) }
            }
            .check(this::class)
    }
}
