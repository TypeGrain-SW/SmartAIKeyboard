package com.github.dm17ryk.smartaikeyboard.screenshots

import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.Button
import androidx.appcompat.app.AlertDialog
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.backup.BackupFile
import com.github.dm17ryk.smartaikeyboard.debug.DebugPrefs
import com.github.dm17ryk.smartaikeyboard.llm.NativeLlm
import com.github.dm17ryk.smartaikeyboard.backup.AppBackupStore
import com.github.dm17ryk.smartaikeyboard.settings.BackupFlow
import com.github.dm17ryk.smartaikeyboard.feedback.FeedbackKind
import com.github.dm17ryk.smartaikeyboard.settings.SettingsActivity
import com.github.dm17ryk.smartaikeyboard.settings.SettingsPage
import com.github.dm17ryk.smartaikeyboard.settings.addYourOwn
import com.github.dm17ryk.smartaikeyboard.settings.askStatsConsent
import com.github.dm17ryk.smartaikeyboard.settings.askWordsAgain
import com.github.dm17ryk.smartaikeyboard.settings.openOnGithub
import com.github.dm17ryk.smartaikeyboard.sound.PieceGroup
import com.github.dm17ryk.smartaikeyboard.sound.UserPacks
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/** The app's dialogs that hold a field, or several answers, opened by the app's own code (#1226). */
enum class AppDialog(private val opener: (SettingsActivity) -> Unit) {
    BACKUP_PASSWORD({ it.press(SettingsPage.BACKUP, R.string.backup_save) }),
    BACKUP_OPEN({ activity ->
        val uri = Uri.parse("content://test/copy.tgbackup")
        val bytes = BackupFile.write(AppBackupStore.collect(activity.applicationContext), "secret".toCharArray())
        shadowOf(activity.contentResolver).registerInputStream(uri, bytes.inputStream())
        BackupFlow.restoreFrom(activity, uri)
        val title = activity.getString(R.string.backup_open_password_title)
        idleUntil("the password is asked") { latest()?.findViewById<android.widget.TextView>(androidx.appcompat.R.id.alertTitle)?.text == title }
    }),
    NEVER_SUGGEST({ it.press(SettingsPage.NEVER_SUGGEST, R.string.never_suggest_add) }),
    ADD_WORD({ it.press(SettingsPage.LEARNED_WORDS, R.string.learned_add_button) }),
    SOUND_NAME({ activity ->
        val root = UserPacks.root(activity)
        checkNotNull(UserPacks.write(root, UserPacks.newId(root), "Taps", 8000, listOf(FloatArray(400) { 0.1f } to PieceGroup.LETTERS)))
        activity.press(SettingsPage.MY_SOUNDS, R.string.my_sounds_rename)
    }),
    MODEL_LINK({ activity ->
        NativeLlm.obstacleSource = { null }
        try {
            addYourOwn(activity)
            idle()
            val choices = latest()!!.listView
            choices.performItemClick(choices.getChildAt(1), 1, 1L)
        } finally {
            NativeLlm.obstacleSource = null
        }
    }),
    REPORT_BUG({ activity ->
        DebugPrefs(activity).enabled = true
        openOnGithub(activity, FeedbackKind.BUG)
    }),
    STATS_CONSENT({ it.askStatsConsent({}, {}) }),
    WORDS_AGAIN({ it.askWordsAgain {} });

    fun open(activity: SettingsActivity): AlertDialog {
        opener(activity)
        idle()
        return latest()!!
    }
}

private fun latest(): AlertDialog? = (ShadowDialog.getLatestDialog() as? AlertDialog)?.takeIf { it.isShowing }

private fun SettingsActivity.press(page: SettingsPage, button: Int) {
    open(page)
    idle()
    val text = getString(button)
    descendants(window.decorView).filterIsInstance<Button>().first { it.text.toString() == text }.performClick()
}

/** The heights, in dp, that a dialog's window has on a screen [screen] dp high: the status bar and the keys are not its. */
fun roomFor(screen: Int, keyboard: Boolean): Int = screen - 24 - if (keyboard) 260 else 48

/** Holds the dialog's window to [heightDp], as the system does with the keyboard open, at the top of the screen. */
fun AlertDialog.limit(heightDp: Int) {
    val density = context.resources.displayMetrics.density
    val window = window!!
    val decor: View = window.decorView
    window.setGravity(Gravity.TOP)
    window.setLayout(window.attributes.width, minOf(decor.height, (heightDp * density).toInt()))
    idle()
}
