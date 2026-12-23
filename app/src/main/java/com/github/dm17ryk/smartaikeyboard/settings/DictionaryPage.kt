package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.Toast
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// "Dictionary & learning": the learning switch, the way to the learned words and to the Never suggest
// words (#45), forget everything. Forget everything learned leaves the Never suggest words: the user
// made that list, the keyboard did not learn it.

fun dictionaryPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val prefs = TypingPrefs(ctx)
    val words = ctx.column()
    val never = ctx.column()
    /** The learned words per language, as the personal data last told it; null until it answers. */
    var learned: String? = null
    fun render() {
        words.removeAllViews()
        words.addView(
            ctx.navRow(SettingsPage.LEARNED_WORDS.glyph, ctx.getString(SettingsPage.LEARNED_WORDS.titleRes), learned ?: ctx.getString(R.string.learned_loading)) {
                host.open(SettingsPage.LEARNED_WORDS)
            },
            navRowParams(ctx),
        )
        never.removeAllViews()
        never.addView(
            ctx.navRow(SettingsPage.NEVER_SUGGEST.glyph, ctx.getString(R.string.never_suggest_title), neverSuggestSummary(ctx)) {
                host.open(SettingsPage.NEVER_SUGGEST)
            },
            navRowParams(ctx),
        )
    }
    /** Asks the personal data for the counts (on its thread, never waited for here), then redraws. */
    fun refresh() {
        render()
        learnedSummary(ctx) { summary ->
            learned = summary
            render()
        }
    }
    render()
    val root = ctx.column {
        addView(ctx.section(R.string.dict_learning_section))
        addView(ctx.switch(R.string.dict_learn_switch, prefs.learnFromTyping) { prefs.learnFromTyping = it })
        addView(ctx.note(R.string.dict_learn_note))

        addView(ctx.section(R.string.dict_saved_section))
        addView(ctx.note(R.string.dict_saved_note))
        addView(words, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Next to the saved words (#45): the words the keyboard must never offer.
        addView(ctx.section(ctx.getString(R.string.never_suggest_title)))
        addView(ctx.note(ctx.getString(R.string.never_suggest_section_note)))
        addView(never, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        addView(ctx.section(R.string.dict_start_over))
        addView(ctx.button(R.string.dict_forget_button) { confirmForget(ctx) { refresh() } })
        addView(ctx.note(R.string.dict_forget_note))
    }
    // Back from the learned words, or from typing: the counts may have changed.
    return PageContent(root, onStart = { refresh() })
}

/** Runs [work] on the main thread. */
internal fun onMain(work: () -> Unit) {
    Handler(Looper.getMainLooper()).post(work)
}

/**
 * "English 12 · Russian 40": the learned words per language, for the link to their page, handed to
 * [done] on the main thread. Counted on the personal data's thread ([PersonalData.allWords]).
 */
private fun learnedSummary(ctx: Context, done: (String) -> Unit) {
    PersonalData.of(ctx).allWords(emptyList()) { all ->
        val counts = all.mapValues { it.value.size }.filterValues { it > 0 }
        val summary = if (counts.isEmpty()) ctx.getString(R.string.dict_learned_none)
        else counts.entries.joinToString(" · ") { (lang, n) -> "${languageName(lang)} $n" }
        onMain { done(summary) }
    }
}

/** "3 words, in every language": the Never suggest words (#45), for the link to their page. Never the words. */
private fun neverSuggestSummary(ctx: Context): String {
    val n = NeverSuggest(ctx).blocked().size
    return if (n == 0) ctx.getString(R.string.never_suggest_summary_none)
    else ctx.resources.getQuantityString(R.plurals.never_suggest_summary, n, n)
}

private fun confirmForget(ctx: Context, onDone: () -> Unit) {
    MaterialAlertDialogBuilder(ctx)
        .setTitle(R.string.dict_forget_title)
        .setMessage(R.string.dict_forget_message)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.dict_forget_yes) { _, _ ->
            forgetEverythingLearned(ctx) { all ->
                if (!all) Toast.makeText(ctx, R.string.dict_forget_failed, Toast.LENGTH_LONG).show()
                onDone()
            }
        }
        .show()
}

/**
 * Forgets everything the keyboard learned, through its one owner ([PersonalData.forgetAll], #736): the
 * learned words, the personal model, any text file left, and how often each long-press option was
 * picked (#120). [done] hears on the main thread whether all of it was deleted; the keyboard reads its
 * data again after the stamp.
 */
internal fun forgetEverythingLearned(ctx: Context, done: (Boolean) -> Unit = {}) {
    PersonalData.of(ctx).forgetAll { all ->
        onMain {
            TypingPrefs(ctx).markDictionaryChanged()
            done(all)
        }
    }
}

/**
 * Applies [change] to the learned words of [lang] through their owner ([PersonalData.editWords]), on
 * its thread; [done] hears on the main thread whether it changed them, after the keyboard was told.
 */
internal fun editLearnedWords(ctx: Context, lang: String, change: (LearnedWords) -> Boolean, done: (Boolean) -> Unit) {
    PersonalData.of(ctx).editWords(lang, change) { changed ->
        onMain {
            if (changed) TypingPrefs(ctx).markDictionaryChanged()
            done(changed)
        }
    }
}
