package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.ui.OldPhoneIcons
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.skins.Skins

/**
 * The settings home's cards (#181): the newest announcement not closed ([News]), then a "Did you know?"
 * tip about a feature not used yet ([Tip]); at most one of each. Each closes with its ✕ and never comes
 * back; following it (Show me, the announcement's button) closes it too, as it has done its job. A closed
 * card leaves its place empty until home is shown again, so a closed tip is not replaced at once.
 * Everything is in the app: nothing is fetched and nothing about the phone's use is sent.
 */
internal fun homeCards(host: SettingsHost): PageContent {
    val ctx = host.activity
    val box = ctx.column()
    fun render() {
        box.removeAllViews()
        val prefs = HomeCardPrefs(ctx)
        if (MoreLanguages.wanted(ctx, prefs)) box.addView(languagesCard(host), cardParams(ctx))
        News.choose(prefs.closedNews)?.let { box.addView(newsCard(host, it), cardParams(ctx)) }
        Tip.choose(Usage.read(ctx), prefs.closedTips)?.let { box.addView(tipCard(host, it), cardParams(ctx)) }
    }
    render()
    // Back from the keyboard: a feature tried meanwhile takes its tip away.
    return PageContent(box, onStart = ::render)
}

private fun cardParams(ctx: Activity) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = ctx.dp(12) }

/** A tip: "Did you know?" and ✕, the feature's glyph and line, and Show me. */
private fun tipCard(host: SettingsHost, tip: Tip): View {
    val ctx = host.activity
    return ctx.card(ctx.getString(R.string.home_tip_heading), onClose = {
        HomeCardPrefs(ctx).closeTip(tip.id)
        DebugLog.textFreeEvent("home_tip_close")
    }) {
        addView(LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(context).apply {
                text = OldPhoneIcons.shown(tip.glyph)
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, LinearLayout.LayoutParams(ctx.dp(GLYPH_DP), WRAP_CONTENT).apply { marginEnd = ctx.dp(8) })
            addView(TextView(context).apply {
                text = ctx.getString(tip.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { marginEnd = ctx.dp(CARD_TEXT_END_DP) })
        addView(ctx.button(ctx.getString(R.string.home_tip_show_me)) {
            HomeCardPrefs(ctx).closeTip(tip.id)
            DebugLog.textFreeEvent("home_tip_show")
            host.openAt(tip.page, tip.targetLabel(ctx))
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = ctx.dp(4) })
    }
}

/** More languages can be downloaded, and the phone is in one the keyboard does not have (#476). */
private fun languagesCard(host: SettingsHost): View {
    val ctx = host.activity
    fun close() = HomeCardPrefs(ctx).closeNews(MoreLanguages.ID)
    return ctx.card(ctx.getString(R.string.page_languages), onClose = ::close) {
        addView(ctx.note(R.string.language_packs_card), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            marginEnd = ctx.dp(CARD_TEXT_END_DP)
        })
        addView(ctx.button(R.string.language_packs_card_open) {
            close()
            host.open(SettingsPage.LANGUAGES)
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }
}

/** An announcement: "New" and ✕, its title, a picture of keys, its text and its button. */
private fun newsCard(host: SettingsHost, news: News): View {
    val ctx = host.activity
    return ctx.card(ctx.getString(R.string.home_news_heading), onClose = {
        HomeCardPrefs(ctx).closeNews(news.id)
        DebugLog.textFreeEvent("home_news_close")
    }) {
        addView(TextView(context).apply {
            text = ctx.getString(news.title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { marginEnd = ctx.dp(CARD_TEXT_END_DP) })
        Skins.byId(news.skin)?.let { skin ->
            // Drawn as it ships, whatever look the user picked: the same picture on every phone.
            val picture = ctx.skinSample(skin, KeyboardStyle().withSkin(skin))
            addView(picture, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = ctx.dp(8)
                bottomMargin = ctx.dp(4)
                marginEnd = ctx.dp(CARD_TEXT_END_DP)
            })
        }
        addView(ctx.note(ctx.getString(news.text)), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            marginEnd = ctx.dp(CARD_TEXT_END_DP)
        })
        addView(ctx.button(ctx.getString(news.action)) {
            HomeCardPrefs(ctx).closeNews(news.id)
            DebugLog.textFreeEvent("home_news_open")
            host.openAt(news.page, news.targetLabel(ctx))
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    }
}

/**
 * A home card, outlined like the crash card: a small [heading] with a ✕ at its end, then [body]. The ✕
 * runs [onClose] and takes the card off the page.
 */
private fun Activity.card(heading: String, onClose: () -> Unit, body: LinearLayout.() -> Unit): View {
    lateinit var card: LinearLayout
    val close = TextView(this).apply {
        text = "✕"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        alpha = 0.7f
        contentDescription = getString(R.string.home_card_close)
        val ripple = TypedValue().also { theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true) }
        setBackgroundResource(ripple.resourceId)
        setOnClickListener {
            onClose()
            (card.parent as? LinearLayout)?.removeView(card)
        }
    }
    val header = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(TextView(context).apply {
            text = heading.uppercase()
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            letterSpacing = 0.08f
            alpha = 0.75f
        }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(close, LinearLayout.LayoutParams(dp(CLOSE_DP), dp(CLOSE_DP)))
    }
    card = column {
        background = outline()
        // The ✕ sits in the corner: its 48dp touch area makes the room at the top and the end.
        setPaddingRelative(dp(16), dp(2), dp(4), dp(12))
        addView(header, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        body()
    }
    return card
}

/** The ✕'s touch area, as the header's back arrow. */
private const val CLOSE_DP = 48

/** A tip's glyph column, as a settings row's. */
private const val GLYPH_DP = 36

/** The texts keep this far from the card's end, the ✕'s side, beyond the card's own 4dp. */
private const val CARD_TEXT_END_DP = 12
