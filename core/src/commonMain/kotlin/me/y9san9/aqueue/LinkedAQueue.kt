package me.y9san9.aqueue

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlin.js.JsName

/**
 * Creates a default implementation of [AQueue]
 */
@JsName("aQueue")
public fun AQueue(): AQueue {
    return LinkedAQueue()
}

/**
 * Serializes requests with a fair [Mutex] per active key.
 */
public class LinkedAQueue : AQueue {
    private val queuesLock = SynchronizedObject()
    private val queues = mutableMapOf<Any, Queue>()

    /**
     * Executes [block] with fine-grained control over concurrency
     *
     * @param key It is guaranteed that requests with the same [key] will be executed consecutively
     * @param context The context that is used to launch new coroutines. You may limit parallelism using context
     * @param block The action to perform
     */
    override suspend fun <T> execute(
        key: Any?,
        context: CoroutineContext,
        block: suspend () -> T
    ): T = withKey(key) {
        val dispatcher = context[ContinuationInterceptor]
        if (dispatcher != null && dispatcher != currentCoroutineContext()[ContinuationInterceptor]) {
            withContext(context) { block() }
        } else {
            // mapInAQueue submits undispatched. Keep blocking transforms off the collector's call stack.
            withContext(context) { async { block() }.await() }
        }
    }

    private suspend inline fun <T> withKey(key: Any?, block: () -> T): T {
        key ?: return block()

        val queue = synchronized(queuesLock) {
            queues.getOrPut(key) { Queue() }.also { it.users++ }
        }
        try {
            return queue.mutex.withLock { block() }
        } finally {
            synchronized(queuesLock) {
                if (--queue.users == 0) queues.remove(key)
            }
        }
    }

    private class Queue {
        val mutex = Mutex()
        var users = 0
    }
}
