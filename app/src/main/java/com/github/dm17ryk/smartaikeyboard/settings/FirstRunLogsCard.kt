package com.github.dm17ryk.smartaikeyboard.settings

import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.RelayLogs
import com.google.android.material.checkbox.MaterialCheckBox

/**
 * The typing logs' card (#455), last on the first-run step ([LogsOffer]): "Anonymous typing stats" and,
 * as an option on top of them, "Also send corrected words", with Turn on and Not now.
 *
 * Nothing is on before the user agrees, in the same consents as Settings > Typing logs: Turn on asks
 * the stats' consent ([askStatsConsent]) and, with the words ticked, then the words' ([askWordsConsent]).
 * Those write the prefs and the consent version, as the switches do. Cancel there turns nothing on and
 * keeps the card. Agreeing to the stats, or Not now, answers it: the card says what happened and never
 * shows again. The words' box starts unticked.
 */
internal fun typingLogsOfferPart(host: SettingsHost): View {
    val ctx = host.activity
    val offer = FirstRunHelp.logsOffer(ctx)
    val words = MaterialCheckBox(ctx).apply {
        text = ctx.getString(R.string.logs_words_switch)
        isChecked = false
    }
    val card = ctx.card {}
    fun answered(text: String) {
        offer.markDone()
        card.removeAllViews()
        card.addView(ctx.bodyText(text))
    }
    card.apply {
        addView(ctx.bodyText(ctx.getString(R.string.first_logs_intro)))
        addView(TextView(ctx).apply {
            text = ctx.getString(R.string.logs_stats_switch)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, ctx.dp(4), 0, 0)
        })
        addView(ctx.note(ctx.getString(R.string.logs_stats_note)))
        addView(words, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(4) })
        addView(ctx.note(ctx.getString(R.string.logs_words_note)))
        addView(ctx.button(ctx.getString(R.string.logs_turn_on)) {
            ctx.askStatsConsent(
                agreed = {
                    // The stats are on: the card is answered, whatever the words' question gets.
                    offer.markDone()
                    val on = { answered("✅ " + ctx.getString(R.string.first_logs_on)) }
                    if (words.isChecked) ctx.askWordsConsent(suggested = false, on) else on()
                },
                declined = {},
            )
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(12) })
        addView(ctx.textButton(ctx.getString(R.string.first_logs_not_now)) {
            answered(ctx.getString(R.string.first_logs_later))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.note(ctx.getString(R.string.first_logs_turn_on_note)))
    }
    return ctx.column {
        addView(ctx.section(ctx.getString(R.string.logs_section)))
        addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(4) })
    }
}
