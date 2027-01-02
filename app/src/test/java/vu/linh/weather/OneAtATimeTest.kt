package vu.linh.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.util.concurrent.CancellationException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class OneAtATimeTest {
    @Test
    fun `gives the running one's answer to who asks meanwhile, unless it is about something else`() {
        val runs = OneAtATime(Duration.ofSeconds(20))
        val count = AtomicInteger()
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val callers = Executors.newCachedThreadPool()
        val work = {
            count.incrementAndGet()
            started.countDown()
            finish.await()
            true
        }
        val first = callers.submit<Boolean> { runs.run("New York", work) }
        started.await()
        val second = callers.submit<Boolean> { runs.run("New York", work) }
        Thread.sleep(200)
        assertFalse(second.isDone)
        finish.countDown()
        assertTrue(first.get() && second.get())
        assertEquals(1, count.get())
        assertTrue("a new one afterwards", runs.run("New York", work))
        assertEquals(2, count.get())
        callers.shutdown()
    }

    @Test
    fun `waits for the end of one about something else, whatever comes of it`() {
        val runs = OneAtATime(Duration.ofSeconds(20))
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val callers = Executors.newCachedThreadPool()
        val slow =
            callers.submit<Boolean> {
                runs.run("New York") {
                    started.countDown()
                    finish.await()
                    error("broken")
                }
            }
        started.await()
        val next = callers.submit<Boolean> { runs.run("London") { true } }
        Thread.sleep(200)
        assertFalse(next.isDone)
        finish.countDown()
        assertTrue(next.get())
        assertThrows(ExecutionException::class.java, slow::get)
        callers.shutdown()
    }

    @Test
    fun `gives up on one that hangs, and starts the next`() {
        val runs = OneAtATime(Duration.ofMillis(300))
        val never = CountDownLatch(1)
        val hang = {
            never.await()
            true
        }
        assertFalse(runs.run("New York", hang))
        assertTrue(runs.run("New York") { true })
    }

    @Test
    fun `stops the one that is running, which can clean up`() {
        val runs = OneAtATime(Duration.ofSeconds(20))
        runs.stop()
        val started = CountDownLatch(1)
        val cleaned = CountDownLatch(1)
        val callers = Executors.newCachedThreadPool()
        val running =
            callers.submit<Boolean> {
                runs.run(null) {
                    started.countDown()
                    try {
                        CountDownLatch(1).await()
                        true
                    } finally {
                        cleaned.countDown()
                    }
                }
            }
        started.await()
        runs.stop()
        assertFalse(running.get())
        assertTrue(cleaned.await(10, TimeUnit.SECONDS))
        assertTrue("a new one afterwards", runs.run(null) { true })
        callers.shutdown()
    }

    @Test
    fun `what was given up asks the internet for nothing more`() {
        val runs = OneAtATime(Duration.ofMillis(300))
        val ended = LinkedBlockingQueue<Result<String>>()
        val work = {
            val stopAt = System.nanoTime() + Duration.ofSeconds(10).toNanos()
            while (!Thread.currentThread().isInterrupted && System.nanoTime() < stopAt) Thread.onSpinWait()
            ended += runCatching { orNull { httpGet("http://localhost:1") }.orEmpty() }
            true
        }
        assertFalse(runs.run(null, work))
        assertTrue(ended.poll(10, TimeUnit.SECONDS)?.exceptionOrNull() is CancellationException)
    }

    @Test
    fun `passes on a failure`() {
        val runs = OneAtATime(Duration.ofSeconds(20))
        assertThrows(IllegalStateException::class.java) { runs.run(null) { error("broken") } }
    }
}
