package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import com.github.dm17ryk.smartaikeyboard.R

/**
 * Opens Android's list of keyboards with [start] and says over it what to tap (#1243): only the switch at the end of
 * our row turns the keyboard on, a tap on the name opens this app again. From now on the wizard's first page says it
 * too, until the keyboard is on ([WizardUi.listOpened]). With the keyboard on already there is nothing to say.
 */
internal fun Activity.openKeyboardList(start: (Intent) -> Unit = ::startActivity) {
    val off = !FirstRunHelp.keyboardEnabled(this)
    WizardUi.listOpened = off
    start(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).markOurRow(this))
    if (off) Toast.makeText(applicationContext, R.string.keyboard_list_switch, Toast.LENGTH_LONG).show()
}

/** Android's settings scroll to the row with this key and mark it for a moment; a keyboard's key is its id. */
private fun Intent.markOurRow(activity: Activity): Intent {
    val id = try {
        activity.getSystemService(InputMethodManager::class.java)
            ?.inputMethodList.orEmpty().firstOrNull { it.packageName == activity.packageName }?.id
    } catch (e: RuntimeException) {
        null
    } ?: return this
    return putExtra(ROW_KEY, id).putExtra(ROW_ARGS, Bundle().apply { putString(ROW_KEY, id) })
}

private const val ROW_KEY = ":settings:fragment_args_key"
private const val ROW_ARGS = ":settings:show_fragment_args"
