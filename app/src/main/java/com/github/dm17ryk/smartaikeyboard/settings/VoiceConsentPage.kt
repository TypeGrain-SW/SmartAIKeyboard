package com.github.dm17ryk.smartaikeyboard.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.Toast
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.voice.VoicePrefs
import com.github.dm17ryk.smartaikeyboard.voice.own.OwnVoice
import com.google.android.material.button.MaterialButton

/** Voice typing may use the microphone: the user agreed on [voiceConsentPage] to either engine, and Android allows it. */
internal fun Context.voiceMicrophoneAllowed(): Boolean =
    VoicePrefs(this).let { it.agreed(own = false) || it.agreed(own = true) } && androidAllowsMicrophone()

private fun Context.androidAllowsMicrophone() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

/**
 * What voice typing does with the microphone (#948), read before Android's own question, as Google Play asks for:
 * what is recorded, when, where it goes. Only Agree goes on to that question; Not now and Back agree to nothing.
 * The phone's recognition and Typegrain's own do different things with the sound, so each has its own text and its own
 * yes: the page comes again when the other one is to listen for the first time.
 * It is shown also when Android allows the microphone already, for My sounds (#542): that was for something else.
 */
internal fun voiceConsentPage(host: SettingsHost): PageContent {
    val ctx = host.activity
    val prefs = VoicePrefs(ctx)
    // The keyboard knows which one is to listen to its language; the settings go by what is chosen.
    val isAsked = ctx.intent.getStringExtra(SettingsActivity.EXTRA_PAGE) == SettingsPage.VOICE_CONSENT.name && ctx.intent.hasExtra(SettingsActivity.EXTRA_OWN_VOICE)
    val own = if (isAsked) ctx.intent.getBooleanExtra(SettingsActivity.EXTRA_OWN_VOICE, false) else OwnVoice.listens(ctx)
    var left = false
    fun leave() {
        if (left || ctx.isFinishing || ctx.isDestroyed) return
        left = true // a second tap must not press Back on the page behind
        ctx.onBackPressedDispatcher.onBackPressed()
    }
    // Android stops asking after two refusals: then only the app's own page in the phone's settings helps.
    val refused = ctx.column {
        visibility = View.GONE
        addView(ctx.statusLine(R.string.voice_consent_refused))
        addView(ctx.button(R.string.voice_consent_app_settings) {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)),
            )
        })
    }
    val root = ReadableColumn(ctx, ctx.resources.getDimensionPixelSize(R.dimen.help_step_max_width)).apply {
        for (text in listOf(
            R.string.voice_consent_what, if (own) R.string.voice_consent_own else R.string.voice_consent_phone, R.string.voice_consent_keep,
            if (ctx.androidAllowsMicrophone()) R.string.voice_consent_change else R.string.voice_consent_after,
        )) addView(ctx.note(text).apply { setPadding(0, ctx.dp(6), 0, ctx.dp(6)) })
        addView(ctx.button(R.string.voice_consent_agree) {
            if (own) prefs.ownDisclosureAccepted = true else prefs.disclosureAccepted = true
            host.askForMicrophone { allowed ->
                if (allowed) {
                    Toast.makeText(ctx, R.string.voice_consent_done, Toast.LENGTH_LONG).show()
                    leave()
                } else {
                    refused.visibility = View.VISIBLE
                }
            }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(16) })
        addView(MaterialButton(ctx, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            setText(R.string.voice_consent_not_now)
            setOnClickListener { leave() }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(refused)
    }
    return PageContent(root)
}
