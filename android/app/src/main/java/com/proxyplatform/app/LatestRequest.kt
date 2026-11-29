package com.proxyplatform.app

import java.util.concurrent.atomic.AtomicLong

/** Late replies from an older selection must never overwrite a newer selection. */
internal class LatestRequest {
    private val generation = AtomicLong()
    fun next(): Long = generation.incrementAndGet()
    fun isCurrent(ticket: Long): Boolean = generation.get() == ticket
}
