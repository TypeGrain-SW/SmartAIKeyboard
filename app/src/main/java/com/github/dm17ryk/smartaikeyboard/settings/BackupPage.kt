package com.github.dm17ryk.smartaikeyboard.settings

import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import com.github.dm17ryk.smartaikeyboard.R

/**
 * Backup and restore (#58): save the settings, the saved words and what the keyboard learned to one
 * file the user keeps, and bring them back from it. What goes in and what never does is
 * [com.github.dm17ryk.smartaikeyboard.backup.BackupContents]; the file is
 * [com.github.dm17ryk.smartaikeyboard.backup.BackupFile]; the dialogs are [BackupFlow].
 */
fun backupPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val root = ctx.column {
        addView(ctx.note(ctx.getString(R.string.backup_intro)))
        addView(ctx.section(ctx.getString(R.string.backup_save_section)))
        addView(ctx.button(ctx.getString(R.string.backup_save)) { BackupFlow.save(host) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.note(ctx.getString(R.string.backup_save_note)))
        addView(ctx.section(ctx.getString(R.string.backup_restore_section)))
        addView(ctx.button(ctx.getString(R.string.backup_restore)) { host.openBackupFile() }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(ctx.note(ctx.getString(R.string.backup_restore_note)))
        addView(ctx.section(ctx.getString(R.string.backup_never_section)))
        addView(ctx.note(ctx.getString(R.string.backup_never)))
        addView(ctx.note(ctx.getString(R.string.backup_where)))
    }
    return PageContent(root)
}
