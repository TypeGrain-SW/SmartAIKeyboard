package com.github.dm17ryk.smartaikeyboard.voice.own

/** A microphone the test speaks into; it opens when the test says so, or at once. */
internal class FakeMicrophone(private val opensAtOnce: Boolean = true) : Microphone {
    var events: Microphone.Events? = null
        private set
    var opens = 0
        private set
    val isOpen get() = events != null

    override fun open(events: Microphone.Events) {
        this.events = events
        opens++
        if (opensAtOnce) events.opened()
    }

    /** What is recorded and not yet read when the user is done. */
    var heldBack: FloatArray? = null

    /** Its thread has ended already: nobody says that there is no more sound. */
    var isBroken = false

    override fun finish() {
        val to = events ?: return
        heldBack?.let { say(it) }
        heldBack = null
        events = null
        if (!isBroken) to.drained()
    }

    override fun close() {
        events = null
    }

    /** Sound for whoever listens; into a closed microphone nobody speaks. */
    fun say(vararg sound: FloatArray) {
        val block = ShortArray(1600)
        for (part in sound) for (at in part.indices step block.size) {
            val count = minOf(block.size, part.size - at)
            for (i in 0 until count) block[i] = (part[at + i] * 32767).toInt().toShort()
            events?.sound(block, count)
        }
    }

    fun fail(problem: Microphone.Problem) {
        val to = events
        events = null
        to?.failed(problem)
    }
}
