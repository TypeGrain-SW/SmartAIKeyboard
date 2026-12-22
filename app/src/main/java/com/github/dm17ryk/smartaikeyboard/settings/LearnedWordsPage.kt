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
import com.github.dm17ryk.smartaikeyboard.engine.BlockedWords
import com.github.dm17ryk.smartaikeyboard.engine.KnownLanguages
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWord
import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.RemovedWord
import com.github.dm17ryk.smartaikeyboard.engine.WordSort
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// "Learned words" (#90): the words the keyboard learned, per language, with where each came from and
// how often it was used. Delete, edit, keep or add a word; restore a removed one.

/** The English name of a known language ([KnownLanguages]); the id of any other. */
internal fun languageName(lang: String): String = KnownLanguages.byId(lang)?.englishName ?: lang

fun learnedWordsPage(host: SettingsHost): PageContent {
    val page = LearnedWordsScreen(host.activity)
    // Back from typing: the keyboard may have learned new words.
    return PageContent(page.root, onStart = page::reload)
}

private class LearnedWordsScreen(private val ctx: Context) {
    private val langs = UserWords.languages(ctx.filesDir)
    private var stores: Map<String, LearnedWords> = load()
    private var lang = langs.firstOrNull { stores.getValue(it).size > 0 } ?: langs.first()
    private var sort = WordSort.NEWEST
    private var query = ""
    /** The Never suggest list (#45), read again on every redraw: its page may have changed it. */
    private var never: BlockedWords = BlockedWords.EMPTY

    private val langRow = FrameLayout(ctx)
    private val list = ctx.column()
    private val removedList = ctx.column()

    private val words: LearnedWords get() = stores.getValue(lang)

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

        addView(ctx.section(R.string.learned_removed_section))
        addView(ctx.note(R.string.learned_removed_note))
        addView(removedList, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    init {
        render()
    }

    private fun load(): Map<String, LearnedWords> = langs.associateWith { UserWords.load(ctx.filesDir, it) }

    /** Reads the files again (the keyboard or this page changed them) and redraws. */
    fun reload() {
        stores = load()
        render()
    }

    private fun render() {
        langRow.removeAllViews()
        langRow.addView(ctx.choiceRow(langs.map { "${languageName(it)} (${stores.getValue(it).size})" }, langs.indexOf(lang)) {
            if (langs[it] != lang) {
                lang = langs[it]
                render()
            }
        })

        list.removeAllViews()
        never = NeverSuggest(ctx).blocked()
        val shown = words.list(query, sort)
        when {
            shown.isEmpty() && query.isNotBlank() -> list.addView(ctx.note(ctx.getString(R.string.learned_no_match, query.trim())))
            shown.isEmpty() -> list.addView(ctx.note(ctx.getString(R.string.learned_none_in, languageName(lang))))
        }
        shown.take(MAX_ROWS).forEach { e -> list.addView(ctx.wordRow(e, e.word in never) { actions(e) }) }
        if (shown.size > MAX_ROWS) list.addView(ctx.note(ctx.getString(R.string.learned_showing, MAX_ROWS, shown.size)))

        removedList.removeAllViews()
        val removed = words.removedList(query)
        if (removed.isEmpty()) removedList.addView(ctx.note(R.string.learned_removed_none))
        removed.take(MAX_ROWS).forEach { r -> removedList.addView(ctx.removedRow(r) { change { it.restore(r.word) } }) }
        if (removed.size > MAX_ROWS) removedList.addView(ctx.note(ctx.getString(R.string.learned_showing, MAX_ROWS, removed.size)))
    }

    /** Changes the words of the shown language on disk (the keyboard follows), then redraws. */
    private fun change(edit: (LearnedWords) -> Boolean): Boolean {
        val changed = editLearnedWords(ctx, lang, edit)
        reload()
        return changed
    }

    /** The actions on one word: keep (or stop keeping), edit, delete, never suggest (or suggest again, #45). */
    private fun actions(e: LearnedWord) {
        val blocked = e.word in never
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
                    0 -> change { it.setKept(e.word, !e.kept) }
                    1 -> editWord(e.word)
                    2 -> if (change { it.remove(e.word, RemovedReason.DELETED, now()) }) {
                        Toast.makeText(ctx, R.string.learned_deleted, Toast.LENGTH_SHORT).show()
                    }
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
            else ctx.refusalText(refusal ?: NeverSuggest.Refusal.FULL, word)
            Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
        } else {
            list.remove(word)
        }
        render()
    }

    private fun editWord(word: String) = wordDialog(ctx.getString(R.string.learned_edit_title), word, ctx.getString(R.string.learned_save)) { typed ->
        val to = LearnedWords.normalize(typed)
        when {
            !LearnedWords.isValid(to) -> ctx.getString(R.string.never_suggest_not_one_word)
            to == word -> null
            !change { it.rename(word, to, now()) } -> ctx.getString(R.string.learned_change_failed)
            else -> null
        }
    }

    private fun addWord() = wordDialog(
        ctx.getString(R.string.learned_add_title, languageName(lang)), "", ctx.getString(R.string.never_suggest_add_action),
    ) { typed ->
        val w = LearnedWords.normalize(typed)
        when {
            !LearnedWords.isValid(w) -> ctx.getString(R.string.never_suggest_not_one_word)
            !change { it.add(w, WordSource.HAND, now()) } -> ctx.getString(R.string.learned_already, w)
            else -> null
        }
    }

    /**
     * A dialog with one word to type. [onDone] returns what is wrong with the word (the dialog then
     * stays open), or null when it was used.
     */
    private fun wordDialog(title: String, start: String, action: String, onDone: (String) -> String?) {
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
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val problem = onDone(field.text.toString())
            if (problem == null) dialog.dismiss() else field.error = problem
        }
    }

    private fun now() = System.currentTimeMillis()

    private companion object {
        /** More rows than this make the page slow to build: search finds the others. */
        const val MAX_ROWS = 200
    }
}

/** A learned word: the word, then where it came from, its uses, when it was added and whether it is never suggested. */
private fun Context.wordRow(e: LearnedWord, neverSuggested: Boolean, onTap: () -> Unit): View = twoLineRow(
    e.word,
    listOfNotNull(
        e.source.label,
        resources.getQuantityString(R.plurals.learned_uses, e.count, e.count),
        e.added.takeIf { it > 0 }?.let { getString(R.string.learned_added, shortDate(it)) },
        getString(R.string.learned_tag_kept).takeIf { e.kept },
        getString(R.string.learned_never_suggested_tag).takeIf { neverSuggested },
    ).joinToString(" · "),
).apply {
    val ripple = TypedValue().also { context.theme.resolveAttribute(android.R.attr.selectableItemBackground, it, true) }
    setBackgroundResource(ripple.resourceId)
    contentDescription = getString(R.string.learned_row_desc, e.word, e.source.label)
    setOnClickListener { onTap() }
}

/** A removed word: why and when, and a Restore button. */
private fun Context.removedRow(r: RemovedWord, onRestore: () -> Unit): View {
    val why = if (r.reason == RemovedReason.EDITED && r.note != null) getString(R.string.learned_changed_to, r.note) else r.reason.label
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

private fun Context.shortDate(millis: Long): String =
    DateUtils.formatDateTime(this, millis, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
