package com.github.dm17ryk.smartaikeyboard.settings

import android.content.Context
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.sound.BuiltInPacks
import com.github.dm17ryk.smartaikeyboard.sound.KeySound
import com.github.dm17ryk.smartaikeyboard.sound.KeySoundPlayer
import com.github.dm17ryk.smartaikeyboard.sound.SoundChoice
import com.github.dm17ryk.smartaikeyboard.sound.SoundProfile
import com.github.dm17ryk.smartaikeyboard.sound.UserPacks
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle

/**
 * The key sound settings (#20) at the top of the Sound & vibration page: the sound (Follow the skin, the
 * user's own sounds, #542, or any pack, #529), the way to My sounds, its volume, silent mode, and buttons to
 * hear each kind of key. The keyboard below the page plays the chosen sound too.
 */
internal fun LinearLayout.addSoundSection(host: SettingsHost) {
    val ctx = host.activity
    val prefs = SoundPrefs(ctx)
    val player = KeySoundPlayer.get(ctx)
    val status = ctx.note("")
    fun showStatus() {
        val reason = player.quietReason()
        status.text = reason?.let(ctx::getString).orEmpty()
        status.visibility = if (reason == null) View.GONE else View.VISIBLE
    }

    val cards = mutableListOf<Pair<View, String>>()
    fun markChosen() {
        val chosen = prefs.choice
        val accent = host.style.theme.accent.top
        cards.forEach { (card, id) -> card.background = ctx.outline(if (id == chosen) accent else OUTLINE, if (id == chosen) 2 else 1) }
    }
    fun pick(id: String) {
        prefs.choice = id
        markChosen()
        player.preview(KeySound.LETTER)
        showStatus()
    }
    cards += ctx.soundCard(ctx.getString(R.string.sound_follow_skin), followSkinLine(ctx, host.style)) { pick(SoundChoice.FOLLOW_SKIN) } to SoundChoice.FOLLOW_SKIN
    // The user's own sounds (#542), next to Follow the skin; made on My sounds, below the cards.
    UserPacks.list(UserPacks.root(ctx)).forEach { p ->
        val name = p.name ?: ctx.getString(R.string.my_sounds_default_name)
        cards += ctx.soundCard(name, ctx.getString(R.string.my_sounds_card_desc)) { pick(p.id) } to p.id
    }
    SoundProfile.entries.forEach { p ->
        val id = BuiltInPacks.id(p)
        cards += ctx.soundCard(ctx.getString(p.title), ctx.getString(p.description)) { pick(id) } to id
    }
    markChosen()

    addView(ctx.section(ctx.getString(R.string.sound_heading)))
    addView(ctx.twoColumns(cards.map { it.first }))
    addView(
        ctx.navRow("🎙️", ctx.getString(R.string.my_sounds_title), ctx.getString(R.string.my_sounds_desc)) {
            host.open(SettingsPage.MY_SOUNDS)
        },
        navRowParams(ctx).apply { topMargin = ctx.dp(8) },
    )
    addView(ctx.slider(ctx.getString(R.string.sound_volume), SoundPrefs.VOLUME_RANGE, prefs.volumePct, "%") {
        prefs.volumePct = it
        showStatus()
    })
    addView(ctx.switch(ctx.getString(R.string.sound_mute_silent), prefs.muteWhenSilent) {
        prefs.muteWhenSilent = it
        showStatus()
    })
    addView(ctx.note(ctx.getString(R.string.sound_mute_silent_note)))

    addView(ctx.subheading(ctx.getString(R.string.sound_try_it)))
    val tries = listOf(
        R.string.sound_try_letter to KeySound.LETTER, R.string.sound_try_space to KeySound.SPACE,
        R.string.sound_try_delete to KeySound.DELETE, R.string.sound_try_enter to KeySound.ENTER,
    )
    addView(ctx.twoColumns(tries.map { (label, kind) -> ctx.button(ctx.getString(label)) { player.preview(kind); showStatus() } }))
    addView(status)
    addView(ctx.note(ctx.getString(R.string.sound_try_keyboard)))
    showStatus()
}

/** Follow the skin's line: which sound the skin worn in [style] brings, or that no skin is on. */
private fun followSkinLine(ctx: Context, style: KeyboardStyle): String {
    val skin = style.chosenSkin?.takeIf { style.wears(it) } ?: return ctx.getString(R.string.sound_follow_skin_none)
    val sound = SoundChoice.forSkin(skin.id)
    return ctx.getString(R.string.sound_follow_skin_now, ctx.getString(skin.name), ctx.getString(sound.title))
}

/** A card with a sound's name and what it sounds like; tapping it picks the sound. */
private fun Context.soundCard(title: String, description: String, onPick: () -> Unit): View = column {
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
