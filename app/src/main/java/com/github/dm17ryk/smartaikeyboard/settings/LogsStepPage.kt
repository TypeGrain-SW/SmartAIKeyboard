package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox

/**
 * The typing logs' first-run step (#455), a short screen of its own right after the help step
 * ([LogsOffer]): "Anonymous typing stats" and, as an option on top of them, "Also send corrected words",
 * with Turn on and Not now. Nothing else is on the screen, so it cannot be scrolled past.
 *
 * Nothing is on before the user agrees, in the same consents as Settings > Typing logs: Turn on asks
 * the stats' consent ([askStatsConsent]) and, with the words ticked, then the words' ([askWordsConsent]).
 * Those write the prefs and the consent version, as the switches do. Cancel there turns nothing on and
 * stays on the step. Before them, an install that never answered the age question (#451) is asked it
 * ([whenOldEnough]); "younger" turns nothing on and stays on the step too. Agreeing to the stats, or Not now (Back too), leaves it for the home list, with a
 * short note of what happened. The words' box starts unticked; it keeps its tick across a rotation
 * (its id lets the view save it).
 *
 * Opening the step marks it shown: it is never offered again, however it is left.
 *
 * The stats already on when the step is built means they were agreed to here before Android rebuilt the
 * screen (a rotation, or the process stopped, while the words' consent was open; that dialog is not
 * restored). Then only the words' part is left: the stats' part is hidden, Turn on asks the words'
 * consent alone (or, unticked, just closes the step), and Not now says the stats are on.
 */
internal fun logsStepPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    FirstRunHelp.logsOffer(ctx).markShown()
    val statsAgreed = RelayLogs.statsOn(ctx)
    var left = false // the step is closing: a second tap must not press Back on the home list too
    fun leave(@androidx.annotation.StringRes note: Int) {
        if (left || ctx.isFinishing || ctx.isDestroyed) return
        left = true
        Toast.makeText(ctx, note, Toast.LENGTH_LONG).show()
        ctx.onBackPressedDispatcher.onBackPressed()
    }
    val words = MaterialCheckBox(ctx).apply {
        id = R.id.logs_step_words
        text = ctx.getString(R.string.logs_words_switch)
        isChecked = false
    }
    // The stats are on: the words' consent if they are ticked, then the step closes.
    fun askWordsThenLeave() {
        val done = { leave(R.string.first_logs_on) }
        if (words.isChecked) ctx.whenOldEnough(onNo = done) { ctx.askWordsConsent(suggested = false) { done() } } else done()
    }
    var asking = false // a consent is on screen: a second tap must not stack another
    lateinit var turnOn: MaterialButton
    turnOn = ctx.button(ctx.getString(R.string.logs_turn_on)) {
        if (asking) return@button
        asking = true
        turnOn.isEnabled = false
        if (RelayLogs.statsOn(ctx)) {
            askWordsThenLeave()
            return@button
        }
        val declined = {
            asking = false
            turnOn.isEnabled = true
        }
        // The age question first, when never answered (#451): "younger" turns nothing on.
        ctx.whenOldEnough(onNo = declined) {
            ctx.askStatsConsent(agreed = { askWordsThenLeave() }, declined = declined)
        }
    }
    val content = ReadableColumn(ctx, ctx.resources.getDimensionPixelSize(R.dimen.help_step_max_width)).apply {
        addView(ctx.stepText(ctx.getString(R.string.first_logs_intro), 15f))
        if (!statsAgreed) {
            addView(ctx.stepText(ctx.getString(R.string.logs_stats_switch), 16f).apply {
                setTypeface(typeface, Typeface.BOLD)
                setPadding(0, ctx.dp(8), 0, 0)
            })
            addView(ctx.note(ctx.getString(R.string.logs_stats_note)))
        }
        addView(words, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(8) })
        addView(ctx.note(ctx.getString(R.string.logs_words_note)))
        addView(turnOn, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(16) })
        addView(MaterialButton(ctx, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            text = ctx.getString(R.string.first_logs_not_now)
            setOnClickListener {
                leave(if (RelayLogs.statsOn(ctx)) R.string.first_logs_on else R.string.first_logs_later)
            }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.note(ctx.getString(R.string.first_logs_turn_on_note)))
    }
    val root = FrameLayout(ctx).apply {
        addView(content, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL))
    }
    return PageContent(root)
}

/** Text at reading size, [sizeSp] large. */
private fun Context.stepText(text: String, sizeSp: Float) = TextView(this).apply {
    this.text = text
    setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
    setPadding(0, dp(4), 0, dp(4))
}
