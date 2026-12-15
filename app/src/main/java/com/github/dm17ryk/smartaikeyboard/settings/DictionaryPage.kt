package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.ime.LongPressPicks
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// "Dictionary & learning": the learning switch, the way to the learned words and to the Never suggest
// words (#45), forget everything. Forget everything learned leaves the Never suggest words: the user
// made that list, the keyboard did not learn it.

fun dictionaryPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val prefs = TypingPrefs(ctx)
    val words = ctx.column()
    val never = ctx.column()
    fun render() {
        words.removeAllViews()
        words.addView(
            ctx.navRow(SettingsPage.LEARNED_WORDS.glyph, SettingsPage.LEARNED_WORDS.title, learnedSummary(ctx)) {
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
    render()
    val root = ctx.column {
        addView(ctx.section("Learning"))
        addView(ctx.switch("Learn from my typing", prefs.learnFromTyping) { prefs.learnFromTyping = it })
        addView(ctx.note(
            "The keyboard learns your words and phrases, the typos you make and where your finger lands on " +
                "the keys, so it corrects and suggests better over time. It stays on this phone and is never " +
                "learned in password or private fields."
        ))

        addView(ctx.section("Saved words"))
        addView(ctx.note("Words the keyboard learned from you. See where each came from, edit or delete it, or add your own."))
        addView(words, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        // Next to the saved words (#45): the words the keyboard must never offer.
        addView(ctx.section(ctx.getString(R.string.never_suggest_title)))
        addView(ctx.note(ctx.getString(R.string.never_suggest_section_note)))
        addView(never, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        addView(ctx.section("Start over"))
        addView(ctx.button("Forget everything learned") { confirmForget(ctx) { render() } })
        addView(ctx.note("Deletes your saved words and everything learned from your typing, in every language, also which long-press options you pick most."))
    }
    // Back from the learned words, or from typing: the counts may have changed.
    return PageContent(root, onStart = { render() })
}

/** "English 12 · Russian 40": the learned words per language, for the link to their page. */
private fun learnedSummary(ctx: Context): String {
    val counts = UserWords.languages(ctx.filesDir).map { lang -> lang to UserWords.load(ctx.filesDir, lang) { null }.size }
    if (counts.all { it.second == 0 }) return "No learned words yet. Add your own."
    return counts.filter { it.second > 0 }.joinToString(" · ") { (lang, n) -> "${languageName(lang)} $n" }
}

/** "3 words, in every language": the Never suggest words (#45), for the link to their page. Never the words. */
private fun neverSuggestSummary(ctx: Context): String {
    val n = NeverSuggest(ctx).blocked().size
    return if (n == 0) ctx.getString(R.string.never_suggest_summary_none)
    else ctx.resources.getQuantityString(R.plurals.never_suggest_summary, n, n)
}

private fun confirmForget(ctx: Context, onDone: () -> Unit) {
    MaterialAlertDialogBuilder(ctx)
        .setTitle("Forget everything learned?")
        .setMessage("Your saved words and everything learned from your typing will be deleted from this phone. This cannot be undone.")
        .setNegativeButton("Cancel", null)
        .setPositiveButton("Forget") { _, _ ->
            forgetEverythingLearned(ctx)
            onDone()
        }
        .show()
}

/**
 * Forgets everything the keyboard learned: the saved and learned words, the personal model, and how
 * often each long-press option was picked (#120). The picks are kept in SharedPreferences, shared with
 * the keyboard in this process, so it orders by the cleared table at its next long press.
 */
internal fun forgetEverythingLearned(ctx: Context) {
    changeSavedWords(ctx) { UserWords.forgetAll(ctx.filesDir) }
    LongPressPicks.of(ctx).clear()
}

/**
 * Changes the saved files so that no keyboard write queued before can bring the old data back:
 * the change is made and stamped under the lock the keyboard's writes take (see
 * UserWords.writeIfUnchanged), so every write queued before it is dropped. The stamp comes after the
 * change: the keyboard reloads as soon as it sees it, and must find the new files.
 */
private fun changeSavedWords(ctx: Context, change: () -> Unit) = synchronized(UserWords.LOCK) {
    change()
    TypingPrefs(ctx).markDictionaryChanged()
}

/**
 * Applies [change] to the learned words of [lang] and saves them when it returns true, stamped as
 * in [changeSavedWords]: read, changed and written under the keyboard's write lock, so no word the
 * keyboard saved meanwhile is lost, and no write it queued before can undo the change.
 */
internal fun editLearnedWords(ctx: Context, lang: String, change: (LearnedWords) -> Boolean): Boolean =
    synchronized(UserWords.LOCK) {
        UserWords.edit(ctx.filesDir, lang, change).also { changed -> if (changed) TypingPrefs(ctx).markDictionaryChanged() }
    }
