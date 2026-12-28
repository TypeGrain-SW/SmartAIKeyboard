package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.text.InputType
import android.text.util.Linkify
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.translate.MlKitStart
import com.github.dm17ryk.smartaikeyboard.translate.MlKitTranslator
import com.github.dm17ryk.smartaikeyboard.translate.PackList
import com.github.dm17ryk.smartaikeyboard.translate.PackList.Note
import com.github.dm17ryk.smartaikeyboard.translate.PackList.State
import com.github.dm17ryk.smartaikeyboard.translate.TranslateLogic
import com.github.dm17ryk.smartaikeyboard.translate.TranslatePrefs

/**
 * Translation language packs (#149, #199): every language Google ML Kit can translate, with Delete for
 * the packs on this phone and Download for the others. A pack downloads only when the user taps Download
 * (here or in the Translate panel), on Wi-Fi only if that is on. ML Kit is not started to show the list:
 * until it has run once there are no packs, and a tap on Download starts it.
 */
internal fun Context.translatePacksSection(): View {
    val list = column()
    val state = note(getString(R.string.packs_reading))
    /** The packs on the phone; null while unknown or unreadable. */
    var downloaded: Set<String>? = null
    var unreadable = false
    var query = ""
    /** What went wrong with a language's last Download or Delete, shown in its row. */
    val errors = HashMap<String, String>()

    lateinit var reload: () -> Unit

    fun render() {
        list.removeAllViews()
        val have = downloaded
        if (have == null) {
            state.text = getString(if (unreadable) R.string.packs_unreadable else R.string.packs_reading)
            state.visibility = View.VISIBLE
            return
        }
        val rows = PackList.rows(MlKitTranslator.languages(), have, MlKitTranslator.downloadingNow()) { languageLabel(it) }
        val shown = PackList.visible(rows, query) {
            listOf(languageLabel(it), TranslateLogic.nativeName(it), TranslateLogic.englishName(it))
        }
        state.text = getString(R.string.packs_no_match, query.trim())
        state.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        val wifiOnly = TranslatePrefs.wifiOnly(this)
        val onWifi = onWifi()
        for (row in shown) {
            val code = row.code
            list.addView(packRow(row, PackList.note(row.state, wifiOnly, onWifi), errors[code],
                onDownload = {
                    errors.remove(code)
                    // The user's tap: ML Kit may start now (#149); the pack downloads, on Wi-Fi only if that is on.
                    MlKitStart.ensure(this)
                    val wifi = TranslatePrefs.wifiOnly(this)
                    DebugLog.event("translate_download", "packs" to code, "wifiOnly" to wifi, "from" to "settings")
                    // The list reloads when the download starts and ends (watch below), so only the error is kept.
                    MlKitTranslator.download(listOf(code), wifi) { e ->
                        if (e != null) errors[code] = getString(R.string.packs_download_failed, e)
                    }
                },
                onDelete = {
                    errors.remove(code)
                    MlKitTranslator.delete(code) { e ->
                        if (e != null) errors[code] = getString(R.string.packs_delete_failed, e)
                        reload()
                    }
                },
            ))
        }
    }

    reload = {
        if (!MlKitStart.everStarted(this)) {
            // ML Kit never ran here (no Translate, no Download), so no pack is on the phone: do not start it to look.
            downloaded = emptySet()
            render()
        } else {
            MlKitStart.ensure(this)
            MlKitTranslator.downloaded { codes ->
                downloaded = codes?.toSet()
                unreadable = codes == null
                render()
            }
        }
    }

    val watcher = { reload() }
    val search = EditText(this).typedText().apply {
        hint = getString(R.string.packs_search_hint)
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        doAfterTextChanged { query = it?.toString().orEmpty(); render() }
    }

    return column {
        addView(section(getString(R.string.packs_title)))
        // Google's rules ask for its name and a link to its site where the app explains Translate (#917).
        addView(note(getString(R.string.packs_about, TranslateLogic.PACK_MB)).also { Linkify.addLinks(it, Linkify.WEB_URLS) })
        addView(switch(getString(R.string.packs_wifi_only), TranslatePrefs.wifiOnly(context)) { on ->
            TranslatePrefs.setWifiOnly(context, on)
            render()
        })
        addView(search, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(state)
        addView(list)
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                MlKitTranslator.watch(watcher)
                reload()
            }

            override fun onViewDetachedFromWindow(v: View) = MlKitTranslator.unwatch(watcher)
        })
    }
}

/**
 * "🇷🇺 Russian · Русский / About 30 MB  [Download]": the name, a line for its state or last [error], and
 * Delete, Download, or a spinner while it downloads (ML Kit reports no progress and cannot cancel).
 */
private fun Context.packRow(row: PackList.Row, noteKind: Note, error: String?, onDownload: () -> Unit, onDelete: () -> Unit): View {
    val code = row.code
    val local = languageLabel(code)
    val native = TranslateLogic.nativeName(code)
    val name = if (native.equals(local, ignoreCase = true)) local else "$local · $native"
    val noteText = when (noteKind) {
        Note.ON_PHONE -> getString(R.string.packs_on_phone)
        Note.SIZE -> getString(R.string.packs_size, TranslateLogic.PACK_MB)
        Note.SIZE_WAITS_FOR_WIFI -> getString(R.string.packs_size_waits, TranslateLogic.PACK_MB)
        Note.DOWNLOADING -> getString(R.string.packs_downloading)
        Note.WAITING_FOR_WIFI -> getString(R.string.packs_waiting_wifi)
    }
    val label = column {
        addView(TextView(context).apply {
            text = TranslateLogic.flag(code) + "  " + name
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        })
        addView(TextView(context).apply {
            text = error ?: noteText
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            alpha = 0.7f
        })
    }
    val action: View = when (row.state) {
        State.DOWNLOADING -> ProgressBar(this).apply { isIndeterminate = true; contentDescription = noteText }
        State.DOWNLOADED -> actionButton(getString(R.string.packs_delete), getString(R.string.packs_delete_desc, local), onDelete)
        State.NOT_DOWNLOADED -> actionButton(
            getString(R.string.packs_download),
            getString(R.string.packs_download_desc, local, TranslateLogic.PACK_MB),
            onDownload,
        )
    }
    return LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(4), 0, dp(4))
        addView(label, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(action, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }
}

/** A row's button: one tap only, until the list is drawn again. */
private fun Context.actionButton(label: String, description: String, onTap: () -> Unit): View {
    lateinit var b: View
    b = button(label) {
        b.isEnabled = false
        onTap()
    }
    b.contentDescription = description
    return b
}

/** Whether the phone is on Wi-Fi (or a cable) now: a Wi-Fi only download waits otherwise. */
private fun Context.onWifi(): Boolean {
    val connectivity = getSystemService(ConnectivityManager::class.java) ?: return false
    val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork) ?: return false
    return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
}
