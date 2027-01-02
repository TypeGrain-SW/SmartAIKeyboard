package com.github.dm17ryk.smartaikeyboard.voice.own

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.exitProcess

/**
 * Recorded sentences through the installed app's own classes, library and light models, on a device, without its
 * microphone. phone_check.ps1 builds and runs it; see README.md. Not part of the app.
 *
 * Arguments: the library, the folder of the app's models, the folder of the sentences (16 kHz 16-bit mono WAV files
 * whose names begin with their language: ru1.wav). The sound comes as fast as a microphone gives it. For each sentence
 * three things are looked at: live words come before the end of the sound, text after a pause comes as well, and after
 * a cancel in the middle nothing comes.
 */
fun main(args: Array<String>) {
    val (library, models, sentences) = args
    System.load(library)
    val check = PhoneCheck()
    val files = File(sentences).listFiles().orEmpty().filter { it.extension == "wav" }.sortedBy { it.name }
    for (file in files) {
        val language = file.name.take(2)
        val model = when (language) {
            "ru", "en", "uk" -> OwnModel.tiny(File(models, ModelFiles.TINY))
            "he" -> OwnModel.tinyHebrew(File(models, ModelFiles.TINY_HEBREW))
            else -> null
        }
        when {
            model == null -> check.bad("${file.name}: no model for \"$language\"")
            model.files.any { !it.isFile } -> check.bad("${file.name}: ${model.name} is not on this device")
            else -> check.sentence(file.name, model, language, wav(file))
        }
    }
    if (files.isEmpty()) check.bad("no sentences")
    println(if (check.bad == 0) "ALL WELL" else "BAD ${check.bad}")
    exitProcess(if (check.bad == 0) 0 else 1)
}

private class PhoneCheck : RunMeter {
    var bad = 0
        private set

    @Volatile
    private var run: RunNumbers? = null
    private val speech = OwnSpeech(
        TinyLoader({ true }), OneThread(), answers = { it() }, memory = { OwnSpeech.Memory(4_000, 2_000) }, meter = this,
    )

    /** Of the whole process; 0 on a PC that does not tell it. */
    override fun memoryMb() = File("/proc/self/status").takeIf { it.exists() }?.readLines()
        ?.firstOrNull { it.startsWith("VmRSS") }?.filter(Char::isDigit)?.toLong()?.div(1024) ?: 0
    override fun now() = System.nanoTime() / 1_000_000
    override fun unloaded(memoryMb: Long) = Unit
    override fun ran(numbers: RunNumbers) {
        run = numbers
    }

    fun bad(what: String) {
        bad++
        println("BAD $what")
    }

    fun sentence(name: String, model: OwnModel, language: String, sound: FloatArray) {
        val live = hear(name, model, language, sound, isPaced = true)
        when {
            live.way == "slow" || live.way == "pause" -> println("$name: this device is too slow for live words")
            live.firstLive == null -> bad("$name: no live words")
            live.firstLive >= sound.size -> bad("$name: no live words before the end of the sound")
        }
        hear(name, model.copy(kind = OwnModel.Kind.AFTER_PAUSE), language, sound, isPaced = false)
        cancel(name, model, language, sound)
    }

    private class Heard(val firstLive: Int?, val way: String?)

    private fun hear(name: String, model: OwnModel, language: String, sound: FloatArray, isPaced: Boolean): Heard {
        run = null
        val finals = Collections.synchronizedList(mutableListOf<String>())
        val fed = AtomicInteger()
        val lives = AtomicInteger()
        var first: Int? = null
        var failed: Refusal? = null
        val done = CountDownLatch(1)
        val listening = speech.listen(model, Hints(), language) {
            when (it) {
                is SpeechEvent.Live -> if (lives.getAndIncrement() == 0) first = fed.get()
                is SpeechEvent.Final -> finals += it.text
                is SpeechEvent.Failed -> {
                    failed = it.why
                    done.countDown()
                }
                SpeechEvent.Ended -> done.countDown()
                else -> Unit
            }
        }
        feed(listening, sound, isPaced, fed)
        listening.finish()
        val isDone = done.await(90, TimeUnit.SECONDS)
        if (!isDone) bad("$name: no end")
        failed?.let { bad("$name: $it") }
        if (isDone && failed == null && finals.all { it.isBlank() }) bad("$name: no text")
        val numbers = run
        println(
            "$name ${numbers?.way}: ${seconds(sound.size)} s of sound, ${"%.2f".format(numbers?.perSecond ?: 0.0)} s of work per second, " +
                (first?.let { "first live words at ${seconds(it)} s, $lives live texts, " } ?: "") +
                "last text ${numbers?.lastTextMs} ms after the end, ${numbers?.memoryAfterMb} MB: ${finals.joinToString(" | ")}",
        )
        return Heard(first, numbers?.way)
    }

    private fun cancel(name: String, model: OwnModel, language: String, sound: FloatArray) {
        val late = AtomicInteger()
        var isCancelled = false
        val lock = Any()
        val listening = speech.listen(model, Hints(), language) { synchronized(lock) { if (isCancelled) late.incrementAndGet() } }
        feed(listening, sound.copyOf(sound.size / 2), isPaced = false)
        Thread.sleep(300)
        listening.cancel()
        // An event that had begun before the cancel may still be on its way through the lock.
        Thread.sleep(20)
        synchronized(lock) { isCancelled = true }
        Thread.sleep(700)
        if (late.get() > 0) bad("$name: ${late.get()} events after the cancel")
    }

    private fun feed(listening: Listening, sound: FloatArray, isPaced: Boolean, fed: AtomicInteger = AtomicInteger()) {
        val began = System.nanoTime()
        for (at in sound.indices step BLOCK) {
            val end = minOf(at + BLOCK, sound.size)
            if (isPaced) Thread.sleep((end * 1000L / SAMPLE_RATE - (System.nanoTime() - began) / 1_000_000).coerceAtLeast(0))
            fed.set(end)
            listening.feed(sound.copyOfRange(at, end))
        }
    }

    private fun seconds(samples: Int) = "%.1f".format(samples / SAMPLE_RATE.toDouble())

    private companion object {
        const val BLOCK = 1600
    }
}

private fun wav(file: File): FloatArray {
    val bytes = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
    var at = 12
    while (String(bytes.array(), at, 4, Charsets.US_ASCII) != "data") at += 8 + bytes.getInt(at + 4)
    return FloatArray(bytes.getInt(at + 4) / 2) { bytes.getShort(at + 8 + it * 2) / 32768f }
}
