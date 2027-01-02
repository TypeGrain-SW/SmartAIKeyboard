package com.github.dm17ryk.smartaikeyboard.voice.own

import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** The one thread of [OwnSpeech]; it starts with the first task. */
internal class OneThread : OwnSpeech.Worker {
    private val executor = ScheduledThreadPoolExecutor(1) { task ->
        Thread(task, "own-speech").apply { isDaemon = true }
    }.apply { removeOnCancelPolicy = true }

    override fun post(task: () -> Unit) = executor.execute(task)

    override fun after(delayMs: Long, task: () -> Unit): () -> Unit {
        val later = executor.schedule(task, delayMs, TimeUnit.MILLISECONDS)
        return { later.cancel(false) }
    }
}
