package com.github.dm17ryk.smartaikeyboard.screenshots

import android.content.DialogInterface
import androidx.appcompat.app.AlertDialog
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import java.util.Locale

/**
 * The title, the buttons and the text of one of the app's dialogs, without its fields (#1226): every
 * dialog's words at once. [AppDialog] opens the ones with fields as the app builds them.
 */
class DialogWords(
    val name: String,
    /** Null for a dialog that has only a text. */
    val title: Int?,
    val positive: Int? = null,
    val negative: Int? = null,
    val neutral: Int? = null,
    /** What stands in the title's or the button's placeholders. */
    val titleArg: Any? = null,
    val positiveArg: Any? = null,
    /** The dialog's text, as the call site joins it; a placeholder in it stays as it is. */
    val message: List<Int> = emptyList(),
) {
    fun show(activity: SettingsActivity): AlertDialog {
        fun text(id: Int, arg: Any?) = if (arg == null) activity.getString(id) else activity.getString(id, arg)
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(title?.let { text(it, titleArg) })
            .setMessage(message.joinToString("\n\n") { activity.getString(it) }.ifEmpty { null })
        positive?.let { builder.setPositiveButton(text(it, positiveArg), null) }
        negative?.let { builder.setNegativeButton(text(it, null), null) }
        neutral?.let { builder.setNeutralButton(text(it, null), null) }
        return builder.show().also { idle() }
    }

    override fun toString() = name

    companion object {
        val BUTTONS = listOf(DialogInterface.BUTTON_NEUTRAL, DialogInterface.BUTTON_NEGATIVE, DialogInterface.BUTTON_POSITIVE)
        private const val OK = android.R.string.ok
        private const val CANCEL = android.R.string.cancel

        val ALL = listOf(
            DialogWords("debug", R.string.debug_consent_title, R.string.logs_turn_on, R.string.common_cancel, message = listOf(R.string.debug_consent_text, R.string.logs_model, R.string.logs_access)),
            DialogWords("debug_relay", R.string.debug_relay_consent_title, R.string.debug_relay_consent_yes, R.string.debug_relay_consent_no, message = listOf(R.string.debug_relay_consent_intro, R.string.debug_consent_text, R.string.logs_model, R.string.logs_access)),
            DialogWords("debug_off", R.string.debug_off_title, R.string.debug_off_yes, R.string.common_cancel),
            DialogWords("help_details", R.string.wizard_help_details, R.string.common_done, neutral = R.string.help_us_privacy),
            DialogWords("stats", R.string.logs_stats_consent_title, R.string.logs_turn_on, R.string.common_cancel, message = listOf(R.string.logs_stats_consent_text, R.string.logs_model, R.string.logs_access)),
            DialogWords("words", R.string.logs_words_consent_title, R.string.logs_turn_on, R.string.common_cancel, message = listOf(R.string.logs_words_consent_text, R.string.logs_model, R.string.logs_access)),
            DialogWords("stats_again", R.string.logs_stats_reask_title, R.string.logs_words_keep, R.string.logs_words_turn_off, message = listOf(R.string.logs_stats_reask_intro, R.string.logs_stats_consent_text, R.string.logs_model, R.string.logs_access)),
            DialogWords("words_again", R.string.logs_words_reask_title, R.string.logs_words_keep, R.string.logs_words_turn_off, message = listOf(R.string.logs_words_reask_intro, R.string.logs_words_consent_text, R.string.logs_model, R.string.logs_access)),
            DialogWords("attach", R.string.help_attach_title, R.string.help_attach_logs, R.string.common_cancel, R.string.help_open_form, message = listOf(R.string.help_attach_text)),
            DialogWords("not_fit", R.string.catalog_not_fit, OK),
            DialogWords("age", R.string.age_title, R.string.age_old_enough, R.string.age_younger, positiveArg = 18, message = listOf(R.string.age_question)),
            DialogWords("model_add", R.string.models_add_title, negative = R.string.common_cancel),
            DialogWords("model_link", R.string.models_link_title, R.string.models_next, R.string.common_cancel, message = listOf(R.string.models_link_message)),
            DialogWords("model_download", R.string.models_download_title, R.string.models_download, R.string.common_cancel, titleArg = "model-q4.gguf", message = listOf(R.string.models_download_message)),
            DialogWords("backup_password", R.string.backup_password_title, R.string.backup_save_with_password, CANCEL, R.string.backup_save_without_password),
            DialogWords("backup_open", R.string.backup_open_password_title, R.string.backup_open, CANCEL),
            DialogWords("backup_confirm", R.string.backup_confirm_title, R.string.backup_confirm_yes, CANCEL, message = listOf(R.string.backup_confirm_message)),
            DialogWords("restore", R.string.home_restore_title, R.string.backup_confirm_yes, R.string.common_cancel, message = listOf(R.string.home_restore_message)),
            DialogWords("feedback_preview", R.string.feedback_preview_title, R.string.feedback_preview_send, R.string.feedback_preview_edit),
            DialogWords("forget", R.string.dict_forget_title, R.string.dict_forget_yes, CANCEL, message = listOf(R.string.dict_forget_message)),
            DialogWords("sound_name", R.string.my_sounds_name, OK, CANCEL),
            DialogWords("sort", R.string.models_sort_by),
            DialogWords("model_delete", R.string.models_delete_title, R.string.models_delete, R.string.common_cancel, titleArg = "Gemma 3 1B", message = listOf(R.string.models_delete_message)),
            DialogWords("no_browser", R.string.links_no_browser_title, R.string.links_copy_link, R.string.links_close, message = listOf(R.string.links_no_browser_text)),
            DialogWords("never_suggest", R.string.never_suggest_add_title, R.string.never_suggest_add_action, R.string.never_suggest_cancel),
            DialogWords("pack_remove", R.string.language_packs_remove_title, R.string.language_packs_remove, R.string.common_cancel, titleArg = "עברית", message = listOf(R.string.language_packs_remove_text)),
            DialogWords("typing_delete", R.string.my_typing_delete_title, R.string.my_typing_delete_yes, CANCEL, message = listOf(R.string.my_typing_delete_message)),
            DialogWords("crash_send", R.string.crash_relay_consent_title, R.string.crash_relay_consent_send, R.string.crash_relay_consent_cancel, message = listOf(R.string.crash_relay_consent_text)),
            DialogWords("crash_auto", R.string.crash_relay_auto_consent_title, R.string.crash_relay_consent_turn_on, R.string.crash_relay_consent_cancel, message = listOf(R.string.crash_relay_consent_text)),
            DialogWords("sounds_delete", null, R.string.my_sounds_delete, CANCEL, message = listOf(R.string.my_sounds_delete_confirm)),
            DialogWords("cut_drop", null, R.string.cut_drop, CANCEL, message = listOf(R.string.cut_drop_ask)),
            DialogWords("cut_again", null, R.string.cut_replace_yes, CANCEL, message = listOf(R.string.cut_replace)),
        )
    }
}

/** Runs [check] on the Settings of a phone [width] dp wide and [height] high in [language] at [fontScale]. */
fun onSmallPhone(language: String, fontScale: Float, height: Int = 640, width: Int = 360, check: (SettingsActivity) -> Unit) {
    val rtl = language == "iw"
    RuntimeEnvironment.setQualifiers(
        listOfNotNull(if (rtl) "iw-rIL" else language, "ldrtl".takeIf { rtl }, "w${width}dp-h${height}dp-${if (width > height) "land" else "port"}-notnight-xhdpi")
            .joinToString("-"),
    )
    RuntimeEnvironment.setFontScale(fontScale)
    Locale.setDefault(Locale.forLanguageTag(if (rtl) "he" else language))
    Robolectric.buildActivity(SettingsActivity::class.java).use { controller ->
        val activity = controller.setup().get()
        idle()
        check(activity)
    }
    idle()
}
