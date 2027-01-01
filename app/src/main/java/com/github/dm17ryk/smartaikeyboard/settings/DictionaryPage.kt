package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.LinearLayout
import android.widget.Toast
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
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
    // Asked at once: Settings runs a page's onStart only when it comes back to the screen, not when
    // the page is opened (#751).
    refresh()
    val root = ctx.column {
        addView(ctx.section(R.string.dict_learning_section))
        addView(ctx.switch(R.string.dict_learn_switch, prefs.learnFromTyping) { prefs.learnFromTyping = it })
        addView(ctx.note(R.string.dict_learn_note))

        // The person's own numbers (#1179): counted only while the switch above is on.
        addView(
            ctx.navRow(SettingsPage.MY_TYPING.glyph, ctx.getString(R.string.my_typing_title), ctx.getString(R.string.my_typing_desc)) { host.open(SettingsPage.MY_TYPING) },
            navRowParams(ctx),
        )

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
 * Runs [work] on the main thread, unless [ctx]'s activity is gone by then (turned, closed, its theme
 * changed): its views and dialogs went with it, and a dialog of it can no longer be dismissed. The page
 * of the new activity asks the owner again.
 */
internal fun onPage(ctx: Context, work: () -> Unit) = onMain { if (!ctx.isGone()) work() }

/** Whether [this] is an activity that is destroyed. */
internal fun Context.isGone(): Boolean = (this as? Activity)?.isDestroyed == true

/**
 * "English 12 · Russian 40": the learned words per language, for the link to their page, handed to
 * [done] on the main thread; a line that says they could not be read when the owner failed. Counted on
 * the personal data's thread ([PersonalData.allWords]).
 */
private fun learnedSummary(ctx: Context, done: (String) -> Unit) {
    PersonalData.of(ctx).allWords(emptyList()) { result ->
        val summary = result.fold({ all ->
            val counts = all.mapValues { it.value.size }.filterValues { it > 0 }
            if (counts.isEmpty()) ctx.getString(R.string.dict_learned_none)
            else counts.entries.joinToString(" · ") { (lang, n) -> "${languageName(ctx, lang)} $n" }
        }, { ctx.getString(R.string.learned_load_failed) })
        onPage(ctx) { done(summary) }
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
                if (!all) Toast.makeText(ctx.applicationContext, R.string.dict_forget_failed, Toast.LENGTH_LONG).show()
                onDone()
            }
        }
        .show()
}

/**
 * Forgets everything the keyboard learned, through its one owner ([PersonalData.forgetAll], #736): the
 * learned words, the personal model, any text file left, and how often each long-press option was
 * picked (#120). The keyboard is told on the main thread (it reads its data again after the stamp),
 * also when the page is gone by then; [done] hears whether all of it was deleted, only while the page
 * is there ([onPage]).
 */
internal fun forgetEverythingLearned(ctx: Context, done: (Boolean) -> Unit = {}) {
    val app = ctx.applicationContext ?: ctx
    PersonalData.of(ctx).forgetAll { all ->
        onMain {
            TypingPrefs(app).markDictionaryChanged()
            if (!ctx.isGone()) done(all)
        }
    }
}

/**
 * Applies [change] to the learned words of [lang] through their owner ([PersonalData.editWords]), on
 * its thread. On the main thread, also when the page is gone by then (its activity was recreated, #751):
 * the keyboard is told when they changed, and a change that failed or is not saved is said in a toast,
 * through the app. [done] hears what it came to, null when it failed, only while the page is there ([onPage]).
 */
internal fun editLearnedWords(ctx: Context, lang: String, change: (LearnedWords) -> Boolean, done: (PersonalData.Edited?) -> Unit) =
    PersonalData.of(ctx).editWords(lang, change) { settled(ctx, it, done) }

/** The same for a word that goes to another language ([PersonalData.moveWord], #1086). */
internal fun moveLearnedWord(ctx: Context, from: String, word: String, home: String, to: String, done: (PersonalData.Edited?) -> Unit) =
    PersonalData.of(ctx).moveWord(from, word, home, to, System.currentTimeMillis()) { settled(ctx, it, done) }

/** The same for the names the user writes with a capital of [lang] ([PersonalData.editCapitals], #811). */
internal fun editLearnedCapitals(ctx: Context, lang: String, change: (LearnedCapitals) -> Boolean, done: (PersonalData.Edited?) -> Unit) =
    PersonalData.of(ctx).editCapitals(lang, change) { settled(ctx, it, done) }

private fun settled(ctx: Context, result: Result<PersonalData.Edited>, done: (PersonalData.Edited?) -> Unit) {
    val app = ctx.applicationContext ?: ctx
    val edited = result.getOrNull()
    onMain {
        if (edited != null && edited != PersonalData.Edited.UNCHANGED) TypingPrefs(app).markDictionaryChanged()
        editedMessage(edited)?.let { Toast.makeText(app, it, Toast.LENGTH_LONG).show() }
        if (!ctx.isGone()) done(edited)
    }
}

/** The toast for a page's change that came to [edited] ([editLearnedWords]); null when all went well. */
internal fun editedMessage(edited: PersonalData.Edited?): Int? = when (edited) {
    null -> R.string.learned_change_failed
    PersonalData.Edited.NOT_SAVED -> R.string.learned_change_not_saved
    PersonalData.Edited.NOT_KEPT -> R.string.learned_change_not_kept
    PersonalData.Edited.SAVED, PersonalData.Edited.UNCHANGED -> null
}
