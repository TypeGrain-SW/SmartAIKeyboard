package com.github.dm17ryk.smartaikeyboard.voice.own

import android.app.ActivityManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.github.dm17ryk.smartaikeyboard.voice.SpeechLibrary
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** [OwnSpeech] on this phone: events on the main thread. One for the whole process, as it holds the model. */
internal fun ownSpeechOfThisPhone(context: Context, files: ModelFiles, meter: RunMeter? = null): OwnSpeech {
    val main = Handler(Looper.getMainLooper())
    return OwnSpeech(
        loader = EachByItsLibrary(
            sherpa = SherpaLoader { SpeechLibrary.shared.load() == SpeechLibrary.Outcome.READY },
            tiny = TinyLoader({ SpeechLibrary.light.load() == SpeechLibrary.Outcome.READY }),
        ),
        worker = OneThread(),
        answers = { main.post(it) },
        memory = phoneMemory(context),
        check = { files.look(it).refusal },
        meter = meter,
    )
}

/** Asks Android each time. */
internal fun phoneMemory(context: Context): () -> OwnSpeech.Memory {
    val manager = context.applicationContext.getSystemService(ActivityManager::class.java)
    return {
        val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        OwnSpeech.Memory(
            total = info.totalMem / MB, free = (info.availMem - info.threshold) / MB,
            short = info.lowMemory, smallPhone = manager.isLowRamDevice,
        )
    }
}

private const val MB = 1024L * 1024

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
