package com.github.dm17ryk.smartaikeyboard.voice.own

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * The texts of the same files without air, for air_check.ps1 (#1221): the installed app's own classes, libraries and
 * models on the listening device. Not part of the app.
 *
 * Arguments: gigaam|tiny, the language, the folder of the app's models, the folder of the WAV files. The sound comes
 * as fast as a microphone gives it. One line a file: its name, a tab, the text.
 */
fun main(args: Array<String>) {
    val (kind, language, folder, sentences) = args
    val models = File(folder)
    val model = when {
        kind == "gigaam" -> OwnModel.gigaAm(File(models, ModelFiles.GIGAAM))
        language == "he" -> OwnModel.tinyHebrew(File(models, ModelFiles.TINY_HEBREW))
        else -> OwnModel.tiny(File(models, ModelFiles.TINY))
    }
    if (kind != "gigaam") System.loadLibrary("typegrain_tinyasr")
    val speech = OwnSpeech(
        EachByItsLibrary(SherpaLoader { true }, TinyLoader({ true })), OneThread(), answers = { it() },
        memory = { OwnSpeech.Memory(4_000, 2_000) },
    )
    for (file in File(sentences).listFiles().orEmpty().filter { it.extension == "wav" }.sortedBy { it.name }) {
        val sound = read(file)
        val heard = java.util.Collections.synchronizedList(mutableListOf<String>())
        val done = CountDownLatch(1)
        val listening = speech.listen(model, Hints(), language) {
            if (it is SpeechEvent.Final) heard += it.text
            if (it is SpeechEvent.Failed) heard += "FAILED ${it.why}"
            if (it == SpeechEvent.Ended || it is SpeechEvent.Failed) done.countDown()
        }
        val began = System.nanoTime()
        for (at in sound.indices step 1600) {
            val end = minOf(at + 1600, sound.size)
            Thread.sleep((end * 1000L / SAMPLE_RATE - (System.nanoTime() - began) / 1_000_000).coerceAtLeast(0))
            listening.feed(sound.copyOfRange(at, end))
        }
        listening.finish()
        done.await(90, TimeUnit.SECONDS)
        println("${file.name}\t${heard.joinToString(" ")}")
    }
    exitProcess(0)
}

private fun read(file: File): FloatArray {
    val bytes = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
    var at = 12
    while (String(bytes.array(), at, 4, Charsets.US_ASCII) != "data") at += 8 + bytes.getInt(at + 4)
    return FloatArray(bytes.getInt(at + 4) / 2) { bytes.getShort(at + 8 + it * 2) / 32768f }
}
