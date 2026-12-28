package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.feedback.AgeGate
import com.github.dm17ryk.smartaikeyboard.feedback.AgeState
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * The age question (#451), neutral: "I am 16 or older" or "I am younger", no birth date. The answer is
 * stored ([AgeGate.answer]; "younger" turns every opt-in data switch off), then [done] runs with where
 * the check stands. Closing the dialog answers nothing.
 */
internal fun Activity.askAge(done: (AgeState) -> Unit) {
    val age = AgeGate.minAge(this)
    fun answer(oldEnough: Boolean) {
        AgeGate.answer(this, oldEnough)
        done(AgeGate.state(this))
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.age_title)
        .setMessage(getString(R.string.age_question, age))
        .setPositiveButton(getString(R.string.age_old_enough, age)) { _, _ -> answer(oldEnough = true) }
        .setNegativeButton(R.string.age_younger) { _, _ -> answer(oldEnough = false) }
        .setOnCancelListener { done(AgeGate.state(this)) }
        .show()
}

/**
 * Runs [onYes] when an opt-in data switch may be turned on: at once when the user said they are old
 * enough, after the age question when they never answered. Otherwise [onNo]: the answer was "younger"
 * (or Google Play says so; a short note then says why), or the question was closed.
 */
internal fun Activity.whenOldEnough(onNo: () -> Unit = {}, onYes: () -> Unit) {
    when (val state = AgeGate.state(this)) {
        AgeState.OLD_ENOUGH -> onYes()
        AgeState.UNANSWERED -> askAge { if (it == AgeState.OLD_ENOUGH) onYes() else onNo() }
        else -> {
            Toast.makeText(this, getString(ageNote(state), AgeGate.minAge(this)), Toast.LENGTH_LONG).show()
            onNo()
        }
    }
}

/**
 * Asks the age question once to an install with a switch on that never answered (from before #451,
 * [AgeGate.needsQuestion]): the switches stay as they were until then, and "younger" turns them off.
 * True when the dialog was shown ([done] runs after the answer); false when nothing is asked.
 */
internal fun Activity.askAgeIfPending(done: () -> Unit): Boolean {
    if (isFinishing || isDestroyed || !AgeGate.needsQuestion(this)) return false
    askAge { done() }
    return true
}

/**
 * Asks whether the user is an adult, before rude words are suggested (#907): neutral, as [askAge] is, and
 * not stored, so turning the switch on again asks again. Nobody who said they are younger than
 * [AgeGate.minAge], or who is by Google Play, is asked: a short note says the setting is for adults.
 * [done] gets true only after "I am 18 or older"; closing the dialog is a no.
 */
internal fun Activity.askAdult(done: (Boolean) -> Unit) {
    fun refuse() {
        Toast.makeText(this, getString(R.string.rude_words_adults, ADULT_AGE), Toast.LENGTH_LONG).show()
        done(false)
    }
    if (AgeGate.blocked(this)) return refuse()
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.age_title)
        .setMessage(getString(R.string.rude_words_question, ADULT_AGE))
        .setPositiveButton(getString(R.string.age_old_enough, ADULT_AGE)) { _, _ -> done(true) }
        .setNegativeButton(R.string.age_younger) { _, _ -> refuse() }
        .setOnCancelListener { done(false) }
        .show()
}

/** From what age rude words can be suggested ([askAdult]). */
internal const val ADULT_AGE = 18

/** What the note above the switches says for [state]. */
@StringRes
internal fun ageNote(state: AgeState): Int = when (state) {
    AgeState.UNANSWERED -> R.string.age_note_unanswered
    AgeState.OLD_ENOUGH -> R.string.age_note_old_enough
    AgeState.YOUNGER -> R.string.age_note_younger
    AgeState.PLAY_UNDER_AGE -> R.string.age_note_play
}

/**
 * The age check on Help & feedback (#451), above the opt-in data switches: a short note of where it
 * stands, with Answer (never answered) or Change my answer; none when Google Play decides. The
 * switches register with [onChange] and follow each answer ([refresh]).
 */
internal class AgeCheckUi(private val activity: Activity) {
    private val listeners = mutableListOf<() -> Unit>()
    private val note: TextView = activity.note("")
    private val button: MaterialButton = MaterialButton(activity, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
        setOnClickListener { activity.askAge { refresh() } }
    }

    /** The note and its button. */
    val view: View = activity.column {
        addView(note)
        addView(button, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    }

    init {
        show()
    }

    /** [listener] runs after each answer, to show the switches as the check now allows. */
    fun onChange(listener: () -> Unit) {
        listeners += listener
    }

    /** Shows where the check stands, here and in every switch. */
    fun refresh() {
        show()
        listeners.forEach { it() }
    }

    private fun show() {
        val state = AgeGate.state(activity)
        note.text = activity.getString(ageNote(state), AgeGate.minAge(activity))
        button.visibility = if (state == AgeState.PLAY_UNDER_AGE) View.GONE else View.VISIBLE
        button.text = activity.getString(if (state == AgeState.UNANSWERED) R.string.age_answer else R.string.age_change)
    }
}
