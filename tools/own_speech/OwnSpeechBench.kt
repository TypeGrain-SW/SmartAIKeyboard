package com.github.dm17ryk.smartaikeyboard.voice.own

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import kotlin.system.exitProcess

/**
 * Runs the app's own speech recognition (voice/own, the very same classes) on a PC with the real models, on
 * recorded sentences whose text is known, and counts the wrong words. See README.md. Not part of the app.
 *
 * Arguments: gigaam|tiny|tinyhebrew, the model's folder, a list (one a line: a 16 kHz 16-bit mono WAV file, a tab, its
 * text), the file for the results, and any of
 *   language=<"ru", for the light models>  detector=<file, for gigaam>  words=<file, one a line>  dictionary=<file, the word first in each line>
 *   part=<n>/<of>    only every <of>-th sentence, to run several parts at once
 *   join=<n>         <n> sentences in one go, without a stop between them
 *   gain=<x>         the sound made louder or quieter first
 *   pause            the light models without live text: each piece after its pause
 *   marks            the result shows where one piece ends and the next begins
 *   cancel           instead of all this: how soon it is ready again after a cancel in the middle of speech
 */
fun main(args: Array<String>) {
    val (kind, dir, list, out) = args
    val options = args.drop(4).associate { it.substringBefore('=') to it.substringAfter('=', "") }
    // Windows has an old onnxruntime.dll of its own, which it would take instead: load ours by its place.
    val native = File(checkNotNull(System.getProperty("java.library.path")))
    if (kind == "gigaam") System.load(File(native, "onnxruntime.dll").path) else System.load(File(native, "typegrain_tinyasr.dll").path)
    val folder = File(dir)
    val model = when (kind) {
        "gigaam" -> OwnModel.gigaAm(folder, File(options.getValue("detector")))
        "tiny" -> OwnModel.tiny(folder)
        "tinyhebrew" -> OwnModel.tinyHebrew(folder)
        else -> error("gigaam, tiny or tinyhebrew")
    }.let { if ("pause" in options) it.copy(kind = OwnModel.Kind.AFTER_PAUSE) else it }
    val language = options["language"].orEmpty()
    val dictionary = options["dictionary"]?.let { file -> File(file).useLines { l -> l.map { it.substringBefore('\t').substringBefore(' ') }.toHashSet() } }
    val hints = Hints(options["words"]?.let { File(it).readLines() }.orEmpty()) { dictionary == null || it in dictionary }
    val gain = options["gain"]?.toFloat() ?: 1f
    val (part, of) = options["part"]?.split('/')?.map(String::toInt) ?: listOf(0, 1)
    val sentences = File(list).readLines().filterIndexed { i, _ -> i % of == part }
        .map { it.split('\t') }.map { (file, text) -> read(File(file), gain) to text }
        .chunked(options["join"]?.toInt() ?: 1) { some ->
            FloatArray(some.sumOf { it.first.size }).also { all ->
                var at = 0
                for ((sound, _) in some) { sound.copyInto(all, at); at += sound.size }
            } to some.joinToString(" ") { it.second }
        }
    if ("cancel" in options) return cancelTest(model, hints, language, sentences.first().first)

    val speech = OwnSpeech(EachByItsLibrary(SherpaLoader { true }, TinyLoader({ true })), AtOnce, answers = { it() }, memory = { OwnSpeech.Memory(16_000, 8_000) })
    var wrong = 0
    var words = 0
    var pieces = 0
    var nanos = 0L
    var live = 0
    val firstAt = mutableListOf<Double>() // seconds of sound until the first live words
    var seconds = 0.0
    // Loads the model, so that its time is not counted.
    speech.listen(model, hints, language) { if (it is SpeechEvent.Failed) error(it.why) }.finish()
    File(out).printWriter().use { file ->
        for ((sound, text) in sentences) {
            val heard = mutableListOf<String>()
            var fed = 0
            var isFirst = true
            val began = System.nanoTime()
            val listening = speech.listen(model, hints, language) {
                if (it is SpeechEvent.Final) heard += it.text
                if (it is SpeechEvent.Live) {
                    live++
                    if (isFirst) firstAt += fed / 16_000.0
                    isFirst = false
                }
                if (it is SpeechEvent.Failed) error(it.why)
            }
            for (at in sound.indices step 1600) {
                fed = minOf(at + 1600, sound.size)
                listening.feed(sound.copyOfRange(at, fed))
            }
            listening.finish()
            nanos += System.nanoTime() - began
            seconds += sound.size / 16_000.0
            pieces += heard.size
            val said = heard.joinToString(" ")
            val written = if ("marks" in options) heard.joinToString(" \u00a6 ") else said
            wrong += distance(plain(text), plain(said))
            words += plain(text).size
            file.println("$text\t$written")
        }
    }
    println("$kind ${options.filterKeys { it in setOf("part", "join", "gain", "language") }} sentences ${sentences.size} pieces $pieces " +
        "wrong $wrong of $words = %.2f%% time per second %.3f".format(100.0 * wrong / words, nanos / 1e9 / seconds))
    if (live > 0) println("live texts $live, the first after %.1f s of sound (middle of ${firstAt.size} sentences)".format(firstAt.sorted()[firstAt.size / 2]))
    exitProcess(0)
}

/** Everything on the caller's thread, in order: the results do not depend on the PC's speed. */
private object AtOnce : OwnSpeech.Worker {
    override fun post(task: () -> Unit) = task()
    override fun after(delayMs: Long, task: () -> Unit): () -> Unit = {}
}

/** With the app's own thread: cancels in the middle of speech and listens again. */
private fun cancelTest(model: OwnModel, hints: Hints, language: String, sound: FloatArray) {
    val speech = OwnSpeech(EachByItsLibrary(SherpaLoader { true }, TinyLoader({ true })), OneThread(), answers = { it() }, memory = { OwnSpeech.Memory(16_000, 8_000) })
    val late = java.util.concurrent.atomic.AtomicInteger()
    for (turn in 0 until 6) {
        val cancelled = java.util.concurrent.atomic.AtomicBoolean()
        val first = speech.listen(model, hints, language) { if (cancelled.get()) late.incrementAndGet() }
        first.feed(sound)
        first.finish()
        Thread.sleep(if (turn == 0) 4000L else 150L * turn)
        val t = System.nanoTime()
        cancelled.set(true)
        first.cancel()
        val done = java.util.concurrent.CountDownLatch(1)
        val returned = System.nanoTime()
        speech.listen(model, hints, language) { if (it == SpeechEvent.Ended) done.countDown() }.finish()
        check(done.await(60, java.util.concurrent.TimeUnit.SECONDS))
        println("cancel returned after %.2f ms, ready again after %.0f ms".format((returned - t) / 1e6, (System.nanoTime() - t) / 1e6))
    }
    println("events after a cancel: ${late.get()}")
    exitProcess(0)
}

private fun read(file: File, gain: Float): FloatArray {
    val bytes = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
    var at = 12
    var isRight = false
    while (true) {
        val name = String(bytes.array(), at, 4, Charsets.US_ASCII)
        val size = bytes.getInt(at + 4)
        if (name == "fmt ") {
            isRight = bytes.getShort(at + 10).toInt() == 1 && bytes.getInt(at + 12) == 16_000 && bytes.getShort(at + 22).toInt() == 16
        }
        if (name == "data") {
            check(isRight) { "not 16 kHz 16-bit mono: $file" }
            return FloatArray(size / 2) { bytes.getShort(at + 8 + it * 2) / 32768f * gain }
        }
        at += 8 + size + size % 2
    }
}

/** The words as they are counted: small letters, without marks, ё as е, without Hebrew points. */
private fun plain(text: String): List<String> {
    val open = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKD)
        .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() || it == '\u0306' }
    return Normalizer.normalize(open, Normalizer.Form.NFC)
        .replace(Regex("(?<=[\\p{L}\\p{N}])['’`׳״\"“”](?=[\\p{L}\\p{N}])"), "")
        .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
}

private fun distance(a: List<String>, b: List<String>): Int {
    var row = IntArray(b.size + 1) { it }
    for ((i, x) in a.withIndex()) {
        val next = IntArray(b.size + 1)
        next[0] = i + 1
        for ((j, y) in b.withIndex()) next[j + 1] = minOf(row[j + 1] + 1, next[j] + 1, row[j] + if (x == y) 0 else 1)
        row = next
    }
    return row.last()
}