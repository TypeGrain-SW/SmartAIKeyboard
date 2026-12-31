package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.content.DialogInterface
import android.text.InputType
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
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

// "Never suggest" (#45): the words the keyboard never offers, puts in or learns, in any language. Add a
// word, remove one. Opened from Dictionary & learning, next to the learned words.

fun neverSuggestPage(host: SettingsHost): PageContent {
    val page = NeverSuggestScreen(host.activity)
    // Back from the learned words, or from a restore: the list may have changed.
    return PageContent(page.root, onStart = page::render)
}

private class NeverSuggestScreen(private val ctx: Context) {
    private val store = NeverSuggest(ctx)
    private val list = ctx.column()

    val root: View = ctx.column {
        addView(ctx.note(ctx.getString(R.string.never_suggest_intro)))
        addView(ctx.button(ctx.getString(R.string.never_suggest_add)) { addWord() })
        addView(ctx.section(ctx.getString(R.string.never_suggest_words_section)))
        addView(list, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.note(ctx.getString(R.string.never_suggest_kept_note)))
    }

    init {
        render()
    }

    fun render() {
        list.removeAllViews()
        val words = store.words()
        if (words.isEmpty()) list.addView(ctx.note(ctx.getString(R.string.never_suggest_empty)))
        words.forEach { word -> list.addView(ctx.blockedRow(word) { remove(word) }) }
    }

    private fun remove(word: String) {
        if (store.remove(word)) Toast.makeText(ctx, R.string.never_suggest_removed, Toast.LENGTH_SHORT).show()
        render()
    }

    private fun addWord() {
        val field = EditText(ctx).typedText().apply {
            hint = ctx.getString(R.string.never_suggest_word_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            isSingleLine = true
        }
        val box = FrameLayout(ctx).apply {
            setPadding(ctx.dp(20), ctx.dp(8), ctx.dp(20), 0)
            addView(field)
        }
        val dialog = MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.never_suggest_add_title)
            .setView(box)
            .setNegativeButton(R.string.never_suggest_cancel, null)
            .setPositiveButton(R.string.never_suggest_add_action, null)
            .show()
        // Set here, not in the builder: a wrong word keeps the dialog open.
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
            val problem = problemWith(field.text.toString())
            if (problem != null) {
                field.error = problem
                return@setOnClickListener
            }
            store.add(field.text.toString())
            dialog.dismiss()
            render()
        }
    }

    /** What is wrong with [typed] as a new word of the list; null when it can be added. */
    private fun problemWith(typed: String): String? = store.refusal(typed)?.let { ctx.refusalText(it, store.listed(typed) ?: typed) }
}

/** Why [word] was not put on the Never suggest list, for the user; for [NeverSuggest.Refusal.ALREADY], [word] is the one that is on it. */
internal fun Context.refusalText(refusal: NeverSuggest.Refusal, word: String): String = when (refusal) {
    NeverSuggest.Refusal.NOT_ONE_WORD -> getString(R.string.never_suggest_not_one_word)
    NeverSuggest.Refusal.NO_LETTERS -> getString(R.string.never_suggest_no_letters)
    NeverSuggest.Refusal.TOO_LONG -> getString(R.string.never_suggest_too_long, BlockedWords.MAX_WORD_LENGTH)
    NeverSuggest.Refusal.ALREADY -> getString(R.string.never_suggest_already, word)
    NeverSuggest.Refusal.FULL -> getString(R.string.never_suggest_full)
}

/** A word of the list, with a Remove button at its end. */
private fun Context.blockedRow(word: String, onRemove: () -> Unit): View = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    minimumHeight = dp(48)
    setPaddingRelative(dp(4), dp(2), 0, dp(2))
    addView(TextView(context).apply {
        text = word
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
    }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    addView(MaterialButton(context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        text = getString(R.string.never_suggest_remove)
        isAllCaps = false
        contentDescription = getString(R.string.never_suggest_remove_desc, word)
        setOnClickListener { onRemove() }
    })
}
