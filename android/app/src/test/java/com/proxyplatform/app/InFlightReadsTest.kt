package com.proxyplatform.app

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class InFlightReadsTest {
    @Test(timeout = 5_000) fun overlappingReadsExecuteOnceAndDoNotCacheResults() {
        val reads = InFlightReads<String, Int>()
        val count = AtomicInteger()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val a = AtomicReference<Int>()
        val b = AtomicReference<Int>()
        val owner = Thread {
            a.set(reads.run("account:resource:language") {
                count.incrementAndGet()
                entered.countDown()
                check(release.await(3, TimeUnit.SECONDS))
                42
            })
        }
        val waiter = Thread { b.set(reads.run("account:resource:language") { count.incrementAndGet(); 99 }) }
        owner.start()
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        waiter.start()
        try {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
            while (waiter.state != Thread.State.WAITING && System.nanoTime() < deadline) Thread.yield()
            assertEquals(Thread.State.WAITING, waiter.state)
        } finally {
            release.countDown()
            owner.join(2_000); waiter.join(2_000)
        }
        assertEquals(42, a.get())
        assertEquals(42, b.get())
        assertEquals(1, count.get())
        assertEquals(7, reads.run("account:resource:language") { count.incrementAndGet(); 7 })
        assertEquals(2, count.get())
    }

    @Test fun doesNotShareDifferentAccountsResourcesOrLanguages() {
        val reads = InFlightReads<String, String>()
        assertEquals("a", reads.run("account-a:wallet:ar") { "a" })
        assertEquals("b", reads.run("account-b:wallet:ar") { "b" })
        assertEquals("plans", reads.run("account-a:plans:en") { "plans" })
    }

    @Test fun failureIsNotRetainedAndDoesNotTriggerReplay() {
        val reads = InFlightReads<String, Int>()
        val failure = IllegalStateException("temporary")
        var attempts = 0
        assertSame(failure, runCatching { reads.run("key") { attempts++; throw failure } }.exceptionOrNull())
        assertEquals(1, attempts)
        assertEquals(10, reads.run("key") { attempts++; 10 })
        assertEquals(2, attempts)
    }

    @Test fun nestedDifferentResourcesCanComplete() {
        val reads = InFlightReads<String, Int>()
        assertEquals(5, reads.run("a") { reads.run("b") { 5 } })
    }
}
