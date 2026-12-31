package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.DialogInterface
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.engine.Casing
import com.github.dm17ryk.smartaikeyboard.ime.NameDictionaries
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.ForgottenWord
import com.github.dm17ryk.smartaikeyboard.engine.KnownLanguages
import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWord
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.NameRules
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.RemovedWord
import com.github.dm17ryk.smartaikeyboard.engine.WordHome
import com.github.dm17ryk.smartaikeyboard.engine.WordSort
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.github.dm17ryk.smartaikeyboard.store.PersonalData
import com.github.dm17ryk.smartaikeyboard.store.PersonalStore
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.Executors

// "Learned words" (#90): the words the keyboard learned, per language, with where each came from and
// how often it was used. Delete, edit, keep or add a word; restore a removed one. The words come from
// their one owner ([PersonalData], #736), loaded and changed on its thread: the page never waits for it.

/**
 * A known language's name ([KnownLanguages]) in the language Settings shows (#775), as a choice starts
 * with it or, with [inText], as a sentence holds it; the id of any other.
 */
internal fun languageName(ctx: Context, lang: String, inText: Boolean = false): String = when {
    KnownLanguages.byId(lang) == null -> lang
    inText -> ctx.languageInText(lang)
    else -> ctx.languageLabel(lang)
}

fun learnedWordsPage(host: SettingsHost): PageContent {
    val page = LearnedWordsScreen(host.activity)
    // Back from typing: the keyboard may have learned new words.
    return PageContent(page.root, onStart = page::reload)
}

private class LearnedWordsScreen(private val ctx: Context) {
    private val data = PersonalData.of(ctx)

    /** The languages with a keyboard dictionary, shown even while empty; any other with data follows them. */
    private val known = KnownLanguages.ids
    private var langs: List<String> = known

    /**
     * The learned words of each language: the owner's own objects, which the keyboard learns into too
     * (their methods are synchronized). Null until the owner first answers.
     */
    private var stores: Map<String, LearnedWords>? = null
    private var lang = langs.first()
    private var sort = WordSort.NEWEST
    private var query = ""
    /** The Never suggest list (#45), read again on every redraw: its page may have changed it. */
    private var never: BlockedWords = BlockedWords.EMPTY

    /** The form of a name the user writes with a capital, by language and word (#679): shown in place of the word. */
    private var forms: Map<String, Map<String, String>> = emptyMap()

    private val langRow = FrameLayout(ctx)
    private val list = ctx.column()
    private val removedList = ctx.column()

    /** The names the keyboard offers and those an undo stops (#811), by language; the section of them is absent when the shown language has none. */
    private var names: Map<String, List<LearnedCapitals.Listed>> = emptyMap()
    private val namesList = ctx.column()

    /** The dictionary's say on names of the languages read so far; one that could not be read is asked for again at the next load. */
    private val rules = ConcurrentHashMap<String, NameRules>()

    /** The languages whose names were listed without a dictionary (none could be read): their rows say only that the name is written so. */
    private var lenient: Set<String> = emptySet()

    /** Counts the loads of the names: an answer that is not of the last one is dropped. */
    private var namesLoad = 0

    private val search = EditText(ctx).typedText().apply {
        hint = ctx.getString(R.string.learned_search_hint)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        isSingleLine = true
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString().orEmpty()
                render()
            }
        })
    }

    val root: View = ctx.column {
        addView(ctx.note(R.string.learned_intro))
        addView(langRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(search, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.choiceRow(intArrayOf(R.string.learned_sort_newest, R.string.learned_sort_most_used), 0) {
            sort = if (it == 1) WordSort.MOST_USED else WordSort.NEWEST
            render()
        })
        addView(ctx.button(R.string.learned_add_button) { addWord() })

        addView(ctx.section(R.string.never_suggest_words_section))
        addView(list, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        addView(namesList, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        addView(ctx.section(R.string.learned_removed_section))
        addView(ctx.note(R.string.learned_removed_note))
        addView(removedList, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    init {
        render()
        reload()
    }

    /** The owner could not read the words, and none were read before: the page says so instead of loading. */
    private var loadFailed = false

    /**
     * Asks the owner for every language's words (the keyboard or this page changed them), then redraws;
     * when it could not read them, the words read before stay, or the page says they could not be read.
     * Nothing happens once the activity is gone ([onPage]). [show]: the language to show then, when it has words.
     */
    private fun reload(show: String?) {
        data.allWords(known) { result ->
            onPage(ctx) {
                result.onSuccess { all ->
                    val first = stores == null
                    stores = all
                    loadFailed = false
                    langs = all.keys.toList()
                    if (first) lang = langs.firstOrNull { all.getValue(it).size > 0 } ?: langs.first()
                    if (show != null && show in all) lang = show
                }.onFailure { loadFailed = stores == null }
                render()
            }
        }
        loadForms()
        loadNames()
    }

    fun reload() = reload(show = null)

    /** Shows the list of [language], where a word just went (#1086); one the page has no tab of yet is asked for. */
    private fun show(language: String) {
        if (language == lang) return
        if (language !in langs) return reload(language)
        lang = language
        render()
    }

    /** The language that is on whose letters [word] has, the shown one first (#1086); null when none has them. */
    private fun homeOf(word: String): String? = WordHome.of(
        word, lang, LanguagesUi.languages(ctx).enabled().map { WordHome.Language(it.id, it.letters()) },
    )

    /** The word [typed] in the small letters of its language, and that language ([homeOf]), null for none or for no word (#1100). */
    private fun wordAndHome(typed: String): Pair<String, String?> {
        val home = LearnedWords.normalize(typed).takeIf(LearnedWords::isValid)?.let(::homeOf)
        return LearnedWords.normalize(Casing.of(home ?: lang).lower(typed)) to home
    }

    /** The form the user writes a name with is only shown: deleting the word deletes it too (#679). */
    private fun loadForms() {
        data.capitalForms(known) { result ->
            onPage(ctx) {
                result.onSuccess { forms = it }
                render()
            }
        }
    }

    /** What a change of the words can change on the page besides the words: the forms and the names (a deleted word's name is gone with it). */
    private fun reloadCapitals() {
        loadForms()
        loadNames()
    }

    /**
     * The names of #811. The owner gives its capitals on its thread ([PersonalData.capitalRows]); the page's own
     * background thread ([NameWork]) reads the dictionary's say on each language that has any
     * ([NameDictionaries]: the keyboard's own copy of its word list, nothing built) and lists them: the owner's
     * thread never waits for a copy of a word list. A language it cannot read has the lenient rule: no word is
     * ordinary, so every name can be seen and deleted.
     */
    private fun loadNames() {
        val app = ctx.applicationContext ?: ctx
        val load = ++namesLoad
        data.capitalRows(known) { result ->
            val rows = result.getOrNull() ?: return@capitalRows
            NameWork.executor.execute {
                val listed = HashMap<String, List<LearnedCapitals.Listed>>()
                val unknown = HashSet<String>()
                for ((language, capitals) in rows) {
                    val languageRules = rules[language] ?: NameWork.open(app, language)?.also { rules[language] = it }
                    if (languageRules == null) unknown += language
                    val names = capitals.listed(
                        ordinary = { languageRules?.isOrdinaryWord(it) ?: false },
                        capitalOnly = { languageRules?.isCapitalOnly(it) ?: false },
                    )
                    if (names.isNotEmpty()) listed[language] = names
                }
                onPage(ctx) {
                    if (load != namesLoad) return@onPage
                    names = listed
                    lenient = unknown
                    render()
                }
            }
        }
    }

    private fun render() {
        langRow.removeAllViews()
        list.removeAllViews()
        removedList.removeAllViews()
        val all = stores
        if (all == null) {
            list.addView(ctx.note(if (loadFailed) R.string.learned_load_failed else R.string.learned_loading))
            return
        }
        namesList.removeAllViews()
        val words = all.getValue(lang)
        langRow.addView(ctx.choiceRow(langs.map { "${languageName(ctx, it)} (${all.getValue(it).size})" }, langs.indexOf(lang)) {
            if (langs[it] != lang) {
                lang = langs[it]
                render()
            }
        })

        never = NeverSuggest(ctx).blocked()
        val shown = words.list(Casing.of(lang).lower(query), sort)
        val offered = listedNames(words)
        when {
            // A search that finds only names has something to show: no word is missing then.
            shown.isEmpty() && query.isNotBlank() -> if (offered.isEmpty()) list.addView(ctx.note(ctx.getString(R.string.learned_no_match, query.trim())))
            shown.isEmpty() -> list.addView(ctx.note(ctx.getString(R.string.learned_none_in, languageName(ctx, lang, inText = true))))
        }
        val written = forms[lang].orEmpty()
        shown.take(MAX_ROWS).forEach { e -> list.addView(ctx.wordRow(e, written[e.word] ?: e.word, never.contains(e.word, Casing.of(lang))) { actions(e) }) }
        if (shown.size > MAX_ROWS) list.addView(ctx.note(ctx.getString(R.string.learned_showing, MAX_ROWS, shown.size)))

        if (offered.isNotEmpty()) {
            namesList.addView(ctx.section(R.string.learned_names_section))
            namesList.addView(ctx.note(R.string.learned_names_note))
            val withDictionary = lang !in lenient
            offered.take(MAX_ROWS).forEach { n -> namesList.addView(ctx.nameRow(n, withDictionary) { nameActions(n) }) }
            if (offered.size > MAX_ROWS) namesList.addView(ctx.note(ctx.getString(R.string.learned_showing, MAX_ROWS, offered.size)))
        }

        val removed = words.removedList(Casing.of(lang).lower(query))
        if (removed.isEmpty()) removedList.addView(ctx.note(R.string.learned_removed_none))
        removed.take(MAX_ROWS).forEach { r -> removedList.addView(ctx.removedRow(r) { change({ it.restore(r.word, now()) }) }) }
        if (removed.size > MAX_ROWS) removedList.addView(ctx.note(ctx.getString(R.string.learned_showing, MAX_ROWS, removed.size)))
    }

    /**
     * The names of the shown language that the search finds. A name that is also a learned word is shown with
     * the learned words (its form in place of the word), not twice.
     */
    private fun listedNames(words: LearnedWords): List<LearnedCapitals.Listed> {
        // A name on the Removed list is offered none, whatever rows an older build counted: it is listed there, not here.
        return names[lang].orEmpty().filter { LearnedWords.matches(it.word, Casing.of(lang).lower(query)) && words.get(it.word) == null && !words.isRemoved(it.word) }
    }

    /** The one action on a name: delete it, so that the keyboard stops offering it and its counts start again. */
    private fun nameActions(n: LearnedCapitals.Listed) {
        MaterialAlertDialogBuilder(ctx)
            .setTitle(n.form)
            .setItems(arrayOf(ctx.getString(R.string.learned_delete))) { _, _ -> deleteName(n.word) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * Deletes the name [word] as a word is deleted ([PersonalData.deleteName]): the row, the counts, and the word
     * on the Removed list, so that the keyboard does not count its capital again. A name the dictionary has as
     * an ordinary word (the lenient list can show one) loses only its row ([editLearnedCapitals]): it was never
     * counted. Whether it is one is asked on the page's own thread ([NameWork]). The name leaves the list once the
     * owner has answered.
     */
    private fun deleteName(word: String) {
        val language = lang
        val app = ctx.applicationContext ?: ctx
        NameWork.executor.execute {
            val languageRules = rules[language] ?: NameWork.open(app, language)?.also { rules[language] = it }
            val ordinary = languageRules?.isOrdinaryWord(word) == true
            onMain {
                if (ordinary) {
                    editLearnedCapitals(ctx, language, { it.forgetWord(ForgottenWord(word)).isNotEmpty() }) { if (!ctx.isGone()) reloadCapitals() }
                } else {
                    // No dictionary to ask whether it is an ordinary word: its counts, pairs and phrases stay.
                    data.deleteName(language, word, now(), withCounts = languageRules != null) { result -> afterDeletion(result.getOrDefault(PersonalStore.Deleted.FAILED), word, language) }
                }
            }
        }
    }

    /** The toast of a deletion, and the redraw: the keyboard is told unless it failed; made through the app, also once the page is gone (#751). */
    private fun afterDeletion(deleted: PersonalStore.Deleted, word: String, language: String) {
        val app = ctx.applicationContext ?: ctx
        onMain {
            if (deleted != PersonalStore.Deleted.FAILED) {
                TypingPrefs(app).markDictionaryChanged()
                // The name of the word (and the form shown beside it) is gone with it, before the owner is asked again.
                val gone = ForgottenWord(word)
                names = names.mapValues { (l, list) -> if (l == language) list.filterNot { gone.isWord(it.word) } else list }
                forms = forms.mapValues { (l, byWord) -> if (l == language) byWord.filterKeys { !gone.isWord(it) } else byWord }
            }
            val message = when (deleted) {
                PersonalStore.Deleted.MADE -> R.string.learned_deleted
                PersonalStore.Deleted.PENDING -> R.string.learned_deleted_pending
                PersonalStore.Deleted.FAILED -> R.string.learned_delete_failed
            }
            Toast.makeText(app, message, if (deleted == PersonalStore.Deleted.MADE) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
            if (!ctx.isGone()) {
                render()
                reloadCapitals()
            }
        }
    }

    /**
     * Changes the words of [language], the shown one unless said, through their owner (the keyboard follows); [done] hears
     * what it came to, null when it failed, after the redraw. A change not saved, or one that failed, is
     * said in a toast, also once the activity is gone; nothing of the page is touched then ([editLearnedWords]).
     */
    private fun change(edit: (LearnedWords) -> Boolean, language: String = lang, done: (PersonalData.Edited?) -> Unit = {}) {
        editLearnedWords(ctx, language, edit) { edited ->
            render()
            // A word restored or renamed can show or hide a name, and change a form shown beside a word.
            if (!ctx.isGone()) reloadCapitals()
            done(edited)
        }
    }

    /**
     * Deletes [word] in the shown language ([PersonalData.deleteWord]). The list changes only once the
     * owner answers: made, or kept durably to be made later (at the next save or start; said in plain
     * words), the word leaves the list for Removed; not made nor kept, or failed, the page says so and the
     * word stays. The keyboard is told, and the toast shown through the app, also when the page is gone
     * by then (its activity was recreated, #751).
     */
    private fun delete(word: String) {
        val language = lang
        data.deleteWord(language, word, now()) { result -> afterDeletion(result.getOrDefault(PersonalStore.Deleted.FAILED), word, language) }
    }

    /** The actions on one word: keep (or stop keeping), edit, delete, never suggest (or suggest again, #45). */
    private fun actions(e: LearnedWord) {
        val blocked = never.contains(e.word, Casing.of(lang))
        val items = arrayOf(
            ctx.getString(if (e.kept) R.string.learned_stop_keeping else R.string.learned_keep),
            ctx.getString(R.string.learned_edit),
            ctx.getString(R.string.learned_delete),
            ctx.getString(if (blocked) R.string.learned_suggest_again else R.string.learned_never_suggest),
        )
        MaterialAlertDialogBuilder(ctx)
            .setTitle(e.word)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> change({ it.setKept(e.word, !e.kept, now()) })
                    1 -> editWord(e.word)
                    2 -> delete(e.word)
                    3 -> neverSuggest(e.word, !blocked)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /**
     * Puts the word on the Never suggest list (#45), or takes it off. The word stays a learned word,
     * so typed exactly it is still kept as typed; the keyboard only stops offering it.
     */
    private fun neverSuggest(word: String, block: Boolean) {
        val list = NeverSuggest(ctx)
        if (block) {
            val refusal = list.refusal(word)
            val message = if (refusal == null && list.add(word)) ctx.getString(R.string.learned_never_suggest_done)
            else ctx.refusalText(refusal ?: NeverSuggest.Refusal.FULL, list.listed(word) ?: word)
            Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
        } else {
            list.suggestAgain(word, Casing.of(lang))
        }
        render()
    }

    /** Changes [word] of the shown language to another; its letters may put it in another language (#1086). */
    private fun editWord(word: String) = wordDialog(ctx.getString(R.string.learned_edit_title), word, ctx.getString(R.string.learned_save)) { typed, report ->
        val (to, home) = wordAndHome(typed)
        when {
            !LearnedWords.isValid(to) -> report(ctx.getString(R.string.never_suggest_not_one_word))
            to == word -> report(null)
            home == null -> report(ctx.getString(R.string.learned_no_language))
            home != lang -> move(word, to, home, report)
            else -> change({ it.rename(word, to, now()) }) { edited ->
                report(if (edited == null || edited == PersonalData.Edited.UNCHANGED) ctx.getString(R.string.learned_change_failed) else null)
            }
        }
    }

    /** [word] of the shown language becomes [to] in the list of [home], which is shown then ([PersonalData.moveWord]). */
    private fun move(word: String, to: String, home: String, report: (String?) -> Unit) =
        moveLearnedWord(ctx, lang, word, home, to) { edited ->
            val failed = edited == null || edited == PersonalData.Edited.UNCHANGED
            render()
            reloadCapitals()
            if (!failed) show(home)
            report(if (failed) ctx.getString(R.string.learned_change_failed) else null)
        }
    private fun addWord() = wordDialog(
        ctx.getString(R.string.learned_add_title, languageName(ctx, lang, inText = true)), "", ctx.getString(R.string.never_suggest_add_action),
    ) { typed, report ->
        val (w, home) = wordAndHome(typed)
        if (!LearnedWords.isValid(w)) {
            report(ctx.getString(R.string.never_suggest_not_one_word))
        } else if (home == null) {
            report(ctx.getString(R.string.learned_no_language))
        } else {
            // A word learned only by use becomes the user's own: a misspelling among them stays as typed (#753).
            // One that is their own already keeps that the user asked for it again (#750); the page says it is there.
            var there = false
            change({ it.askFor(w, WordSource.HAND, now()).also { asked -> there = asked == LearnedWords.Asked.AGAIN } != LearnedWords.Asked.NOTHING }, home) { edited ->
                val already = there || edited == PersonalData.Edited.UNCHANGED
                if (edited != null && !already) show(home)
                report(
                    when {
                        edited == null -> ctx.getString(R.string.learned_change_failed)
                        already -> ctx.getString(R.string.learned_already, w)
                        else -> null
                    },
                )
            }
        }
    }

    /**
     * A dialog with one word to type. [onDone] is given the word and reports, on the main thread, what
     * is wrong with it (the dialog then stays open), or null once it was used. A report that comes
     * after the activity is gone is dropped (the dialog went with it), never passed to the dialog.
     */
    private fun wordDialog(title: String, start: String, action: String, onDone: (String, (String?) -> Unit) -> Unit) {
        val field = EditText(ctx).typedText().apply {
            setText(start)
            setSelection(start.length)
            hint = ctx.getString(R.string.never_suggest_word_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = true
        }
        val box = FrameLayout(ctx).apply {
            setPadding(ctx.dp(20), ctx.dp(8), ctx.dp(20), 0)
            addView(field)
        }
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(title)
            .setView(box)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(action, null)
            .show()
        // Set here, not in the builder: a wrong word keeps the dialog open.
        val positive = dialog.getButton(DialogInterface.BUTTON_POSITIVE)
        positive.setOnClickListener {
            positive.isEnabled = false // one answer at a time
            onDone(field.text.toString()) { problem ->
                if (ctx.isGone() || !dialog.isShowing) return@onDone
                positive.isEnabled = true
                if (problem == null) dialog.dismiss() else field.error = problem
            }
        }
    }

    private fun now() = System.currentTimeMillis()

    private companion object {
        /** More rows than this make the page slow to build: search finds the others. */
        const val MAX_ROWS = 200
    }
}

/** A learned word: the word, then where it came from, its uses, when it was added and whether it is never suggested. */
private fun Context.wordRow(e: LearnedWord, title: String, neverSuggested: Boolean, onTap: () -> Unit): View = twoLineRow(
    title,
    listOfNotNull(
        e.source.label(this),
        resources.getQuantityString(R.plurals.learned_uses, e.count, e.count),
        e.added.takeIf { it > 0 }?.let { getString(R.string.learned_added, shortDate(it)) },
        getString(R.string.learned_tag_kept).takeIf { e.kept },
        getString(R.string.learned_never_suggested_tag).takeIf { neverSuggested },
    ).joinToString(" · "),
).apply {
    val ripple = TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }
    setBackgroundResource(ripple.resourceId)
    contentDescription = getString(R.string.learned_row_desc, title, e.source.label(context))
    setOnClickListener { onTap() }
}

/**
 * A name the keyboard offers with its capital (or would, once an undo is past, #811): the form, and which of the
 * two it is. [withDictionary]: the dictionary was read; without it the page cannot tell whether the keyboard
 * offers the name, so it says only how the name is written.
 */
private fun Context.nameRow(n: LearnedCapitals.Listed, withDictionary: Boolean, onTap: () -> Unit): View {
    val state = getString(
        when {
            n.stoppedByUndo -> R.string.learned_name_stopped
            withDictionary -> R.string.learned_name_offered
            else -> R.string.learned_name_written
        },
    )
    return twoLineRow(n.form, state).apply {
        val ripple = TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }
        setBackgroundResource(ripple.resourceId)
        contentDescription = getString(R.string.learned_row_desc, n.form, state)
        setOnClickListener { onTap() }
    }
}

/** A removed word: why and when, and a Restore button. */
private fun Context.removedRow(r: RemovedWord, onRestore: () -> Unit): View {
    val why = if (r.reason == RemovedReason.EDITED && r.note != null) getString(R.string.learned_changed_to, r.note) else r.reason.label(this)
    return twoLineRow(r.word, "$why · ${shortDate(r.removedAt)}").apply {
        addView(MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = getString(R.string.learned_restore)
            isAllCaps = false
            contentDescription = getString(R.string.learned_restore_desc, r.word)
            setOnClickListener { onRestore() }
        })
    }
}

private fun Context.twoLineRow(title: String, detail: String) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    minimumHeight = dp(48)
    setPaddingRelative(dp(4), dp(6), 0, dp(6))
    addView(column {
        addView(TextView(context).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        })
        addView(TextView(context).apply {
            text = detail
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            alpha = 0.7f
        })
    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
}

/**
 * Where the Learned words page reads the dictionary's say on names (#811): [executor] is its own background
 * thread, never the main thread nor the personal data's own (a copy of a word list can hold that one for long);
 * [open] reads the say of one language, null when it cannot be read (tests put their own).
 */
internal object NameWork {
    @JvmStatic var executor: Executor = Executors.newSingleThreadExecutor { r -> Thread(r, "learned-names").apply { isDaemon = true } }
    @JvmStatic var open: (Context, String) -> NameRules? = NameDictionaries::open
}

private fun Context.shortDate(millis: Long): String =
    DateUtils.formatDateTime(this, millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
