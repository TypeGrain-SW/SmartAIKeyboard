package com.github.dm17ryk.smartaikeyboard.voice.own

import com.github.dm17ryk.smartaikeyboard.voice.own.SpeechModels.State

/** The speech models as the test wants them (#999): what is here, what a catalogue would offer, and what was asked for. */
class FakeSpeechModels : SpeechModels {
    val states = SpeechModel.entries.associateWith<SpeechModel, State> { State.Absent() }.toMutableMap()
    val offers = mutableMapOf<SpeechModel, Long>()
    val unfits = mutableMapOf<SpeechModel, SpeechModels.Unfit>()
    val calls = mutableListOf<String>()
    val updates = mutableMapOf<SpeechModel, Long>()

    /** How often a model's files were looked at. */
    var looks = 0

    override var listener: (() -> Unit)? = null
    override var canCheck = false
    override var listProblem: SpeechModels.Problem? = null
    override fun check() { calls += "check" }

    fun set(model: SpeechModel, state: State) {
        states[model] = state
        listener?.invoke()
    }

    override fun unfit(model: SpeechModel) = unfits[model]
    override fun state(model: SpeechModel) = states.getValue(model).also { looks++ }
    override fun update(model: SpeechModel) = updates[model]
    override fun offer(model: SpeechModel) = offers[model]
    override fun download(model: SpeechModel) { calls += "download $model" }
    override fun cancel(model: SpeechModel) { calls += "cancel $model" }
    override fun remove(model: SpeechModel) { calls += "remove $model" }
}