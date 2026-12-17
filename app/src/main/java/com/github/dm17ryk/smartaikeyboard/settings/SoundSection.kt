package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.sound.KeySound
import com.github.dm17ryk.smartaikeyboard.sound.KeySoundPlayer
import com.github.dm17ryk.smartaikeyboard.sound.SoundProfile

/**
 * The key sound settings (#20) at the top of the Sound & vibration page: the sound, its volume, silent
 * mode, and buttons to hear each kind of key. The keyboard below the page plays the chosen sound too.
 */
internal fun LinearLayout.addSoundSection(host: SettingsHost) {
    val ctx = host.activity
    val prefs = SoundPrefs(ctx)
    val player = KeySoundPlayer.get(ctx)
    val status = ctx.note("")
    fun showStatus() {
        val reason = player.quietReason()
        status.text = reason.orEmpty()
        status.visibility = if (reason == null) View.GONE else View.VISIBLE
    }

    val cards = mutableListOf<Pair<View, SoundProfile?>>()
    fun markChosen() {
        val chosen = prefs.profile
        val accent = host.style.theme.accent.top
        cards.forEach { (card, p) -> card.background = ctx.outline(if (p == chosen) accent else OUTLINE, if (p == chosen) 2 else 1) }
    }
    (listOf(null) + SoundProfile.entries).forEach { p ->
        cards += ctx.profileCard(p) {
            prefs.profile = p
            markChosen()
            player.preview(KeySound.LETTER)
            showStatus()
        } to p
    }
    markChosen()

    addView(ctx.section("Sound"))
    addView(ctx.twoColumns(cards.map { it.first }))
    addView(ctx.slider("Sound volume", SoundPrefs.VOLUME_RANGE, prefs.volumePct, "%") {
        prefs.volumePct = it
        showStatus()
    })
    addView(ctx.switch("Mute when the phone is silent", prefs.muteWhenSilent) {
        prefs.muteWhenSilent = it
        showStatus()
    })
    addView(ctx.note("On: on silent or vibrate, the keys make no sound. Off: the keys always sound, at the media volume."))

    addView(ctx.subheading("Try it"))
    val tries = listOf("Letter" to KeySound.LETTER, "Space" to KeySound.SPACE, "Delete" to KeySound.DELETE, "Enter" to KeySound.ENTER)
    addView(ctx.twoColumns(tries.map { (label, kind) -> ctx.button(label) { player.preview(kind); showStatus() } }))
    addView(status)
    addView(ctx.note("Or type on the keyboard below."))
    showStatus()
}

/** A card with the profile's name and what it sounds like; tapping it picks the profile. */
private fun Context.profileCard(profile: SoundProfile?, onPick: () -> Unit): View = column {
    val title = getString(profile?.title ?: R.string.sound_follow)
    val description = getString(profile?.description ?: R.string.sound_follow_description)
    setPadding(dp(10), dp(8), dp(10), dp(10))
    addView(TextView(context).apply {
        text = title
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
    })
    addView(TextView(context).apply {
        text = description
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        alpha = 0.75f
    })
    contentDescription = "$title. $description"
    setOnClickListener { onPick() }
}
