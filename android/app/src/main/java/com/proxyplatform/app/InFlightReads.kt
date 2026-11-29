package com.proxyplatform.app

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException

/** Shares overlapping reads only. Completed values, failures and credentials are not cached. */
internal class InFlightReads<K, V> {
    private val pending = ConcurrentHashMap<K, CompletableFuture<V>>()

    fun run(key: K, read: () -> V): V {
        val owned = CompletableFuture<V>()
        val existing = pending.putIfAbsent(key, owned)
        if (existing != null) {
            try {
                return existing.get()
            } catch (failure: ExecutionException) {
                throw failure.cause ?: failure
            } catch (interrupted: InterruptedException) {
                Thread.currentThread().interrupt()
                throw interrupted
            }
        }
        try {
            return read().also { owned.complete(it) }
        } catch (failure: Throwable) {
            owned.completeExceptionally(failure)
            throw failure
        } finally {
            pending.remove(key, owned)
        }
    }
}
