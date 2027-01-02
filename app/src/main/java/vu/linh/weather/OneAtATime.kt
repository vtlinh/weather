package vu.linh.weather

import java.time.Duration
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread

/**
 * Runs some work once at a time, and for no longer than [limit]: who asks for the same while it is running gets that run's
 * answer, and who asks for something else waits for its end. After the limit everyone gets false. Work that hangs then no
 * longer keeps the next from starting.
 */
class OneAtATime(
    private val limit: Duration,
) {
    private class Run(
        val subject: Any?,
        val answer: FutureTask<Boolean>,
        val stopAt: Long,
    ) {
        val isRunning get() = !answer.isDone && System.nanoTime() < stopAt
    }

    private var last: Run? = null

    /** Blocking. The answer of a run about another [subject] would be of no use. */
    fun run(
        subject: Any?,
        work: () -> Boolean,
    ): Boolean {
        while (true) {
            val run = synchronized(this) { last?.takeIf { it.isRunning } ?: start(subject, work) }
            val isSame = run.subject == subject
            try {
                val answer = answerOf(run)
                if (isSame) return answer
            } catch (e: ExecutionException) {
                if (isSame) throw e.cause ?: e
            }
        }
    }

    private fun answerOf(run: Run): Boolean =
        try {
            run.answer.get(run.stopAt - System.nanoTime(), TimeUnit.NANOSECONDS)
        } catch (_: TimeoutException) {
            run.answer.cancel(true)
            false
        } catch (_: CancellationException) {
            false
        }

    /** Interrupts the work that is running, if any. Who waits for it gets false. */
    @Synchronized
    fun stop() {
        last?.answer?.cancel(true)
    }

    val isRunning: Boolean
        @Synchronized get() = last?.isRunning == true

    private fun start(
        subject: Any?,
        work: () -> Boolean,
    ): Run {
        val run = Run(subject, FutureTask(work), System.nanoTime() + limit.toNanos())
        last = run
        thread(isDaemon = true) { run.answer.run() }
        return run
    }
}
