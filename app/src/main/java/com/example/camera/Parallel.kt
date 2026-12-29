package com.example.camera

import java.util.concurrent.atomic.AtomicInteger

/**
 * Runs image strips on every CPU core. Each thread takes the next free strip, so fast cores
 * do more of the work instead of waiting for slow ones. [worker] creates one thread's buffers
 * and returns its strip function.
 */
object Parallel {

    private val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

    fun strips(
        height: Int,
        stripRows: Int,
        maxThreads: Int = cores,
        worker: () -> (top: Int, rows: Int) -> Unit,
    ) {
        val next = AtomicInteger()
        var failure: Throwable? = null
        val threads = List(maxThreads.coerceIn(1, cores)) {
            Thread {
                try {
                    val work = worker()
                    while (true) {
                        val index = next.getAndIncrement()
                        val top = index * stripRows
                        if (top >= height) break
                        work(top, minOf(stripRows, height - top))
                    }
                } catch (t: Throwable) {
                    failure = t
                }
            }.apply { start() }
        }
        threads.forEach { it.join() }
        failure?.let { throw it }
    }
}
