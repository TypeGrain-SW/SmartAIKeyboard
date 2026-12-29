package com.github.dm17ryk.smartaikeyboard.ime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.View
import android.view.inputmethod.InputConnection
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.feedback.AiResult
import com.github.dm17ryk.smartaikeyboard.feedback.AiRun
import com.github.dm17ryk.smartaikeyboard.translate.DrawMe
import com.github.dm17ryk.smartaikeyboard.translate.Luma
import com.github.dm17ryk.smartaikeyboard.translate.PictureArt
import com.github.dm17ryk.smartaikeyboard.ui.PictureArtPanelView
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardStyle
import com.github.dm17ryk.smartaikeyboard.ui.theme.KeyboardTheme

/**
 * Runs the Picture to art panel (#217): draws the picked picture as characters with the chosen mode,
 * width, invert and contrast, redrawn at every change, and puts it in at the cursor (Insert) or on the
 * clipboard (Copy), in a code block when that is on. The width and the code block are remembered per app,
 * the rest once ([ArtChoices]). The picture is kept only while the panel is open. While the width slider
 * is dragged the art is redrawn at most every [SLIDE_REDRAW_MS], and the width is kept when it is let go
 * (#236). Taller asks the keyboard for more height while the panel is open, for a larger preview. The
 * status line counts the characters and warns when the app can't take the art as it is ([ArtStatus], #300).
 *
 * "Draw me a rose" ([draw]) uses the same panel: the request picks an emoji ([DrawMe]: the table, the
 * keyboard's emoji hints, then the on-device model), which is drawn large ([EmojiPicture]) and shown as
 * art, in Braille to start with. Insert puts the art in place of the request typed before the cursor.
 */
class PictureArtPanelController(
    private val context: Context,
    private val host: Host,
    makeModel: () -> EmojiPicker = { DrawMeModel(context) },
) {

    /** What the panel needs from the keyboard service. */
    interface Host {
        val inputConnection: InputConnection?
        /** Ends the word being typed, so the field holds plain text. */
        fun finishWord()
        /** Opens the photo picker again for another picture. */
        fun pickPicture()
        /** The keyboard's emoji hint for [word] in the language typed, or null. */
        fun emojiHint(word: String): String?
        fun feedback(v: View)
        /** Makes the area of the panel taller (about 70% of the screen for the whole keyboard), or as the keys again. */
        fun setTaller(on: Boolean)
        /** Opens the report of a bad AI result (#676). */
        fun report(result: AiResult)
        fun close()
    }

    private val choices by lazy { ArtChoices.of(context) }
    private val model by lazy(makeModel)

    private var picture: Luma? = null
    /** The app the choices are remembered for; null when unknown, private or incognito (nothing is remembered). */
    private var app: String? = null
    /** The app the art goes into, also when nothing is remembered: its defaults and limits (#300). */
    private var target: String? = null
    private var look = ArtChoices.Look()
    private var perApp = ArtChoices.PerApp()
    /** The art as drawn now, without the code block; empty for a blank picture. */
    private var art = ""
    /** The art as drawn now is in the field already: a second Insert does not add it twice. */
    private var inserted = false

    /** The emoji drawn for "Draw me", or null for a picked picture. */
    private var subject: String? = null
    /** The request typed before the cursor, which Insert replaces; null for a selection or a picture. */
    private var request: String? = null
    /**
     * Draw me's run, for a report of its drawing (#676), when the AI model picked the emoji. Null for a picked
     * picture, an emoji the user typed, and one from our own word table or the emoji hints: those are no AI.
     */
    private var drawing: AiRun? = null
    /** The keyboard may remember things here: false in a private field, and once incognito was on. */
    private var remembers = false
    /** What the panel says in place of art (no picture for a word, the model at work); null to draw. */
    private var note: String? = null

    /** A redraw is waiting while the width slider is dragged. */
    private var redrawPending = false
    private val redrawLater = Runnable {
        redrawPending = false
        redraw()
    }

    val view = PictureArtPanelView(context).also { v ->
        v.onAbc = { host.close() }
        v.onMode = { mode -> changeLook(look.copy(mode = mode)) }
        v.onInvert = { on -> changeLook(look.copy(invert = on)) }
        v.onContrast = { contrast -> changeLook(look.copy(contrast = contrast)) }
        v.onTaller = { on -> changeTaller(on) }
        v.onWidth = { width, done -> changeWidth(width, done) }
        v.onCodeBlock = { on -> changePerApp(perApp.copy(codeBlock = on)) }
        v.onPicture = { host.pickPicture() }
        v.onCopy = { copy() }
        v.onInsert = { insert() }
        v.onReport = { report() }
        v.feedback = { host.feedback(it) }
    }

    /**
     * Shows [picture] as art for [app] (null: unknown). [remember]: the choices may be remembered for it
     * (not in a private field or incognito, where the app's defaults are used and nothing is kept).
     */
    fun open(picture: Luma, app: String?, remember: Boolean) {
        start(app, remember, choices.look())
        this.picture = picture
        redraw()
    }

    /** The keyboard's Back: closes an open drop-down list; true when one was open. */
    fun back(): Boolean = view.closeMenu()

    /** A drop-down list is open, so Back closes it rather than the keyboard. */
    val canGoBack: Boolean get() = view.menuOpen

    /** Incognito was switched on while the panel is open (#36): from now on nothing is remembered. */
    fun stopRemembering() {
        app = null
        remembers = false
    }

    /**
     * "Draw me": the request at the end of [text] (the text before the cursor, or the selection) is drawn
     * for [app] (null: unknown; [remember] as for [open]). [typed]: the text is the one before the cursor, so
     * Insert replaces the request; a selection is replaced by Insert anyway. [useModel]: the on-device
     * model may pick the emoji when nothing else does (never in a password field).
     */
    fun draw(text: String, typed: Boolean, app: String?, remember: Boolean, useModel: Boolean) {
        // Drawn emoji start in Braille: it keeps one width in most phone fonts; invert, contrast and taller stay.
        start(app, remember, choices.look().copy(mode = PictureArt.DEFAULT_MODE))
        remembers = remember
        val found = DrawMe.parse(text) { host.emojiHint(it) }
        if (found == null || found.query.isEmpty() && found.emoji == null) {
            logDrawn(DrawMe.Found.NONE)
            showNote(context.getString(R.string.panel_draw_what, DrawMe.suggestions(text).first()))
            return
        }
        request = if (typed) text.substring(found.start) else null
        val emoji = found.emoji
        when {
            emoji != null -> drawEmoji(emoji, found.found)
            useModel && model.ready() -> askModel(found.query)
            else -> noPicture(found.query, null)
        }
    }

    /** The panel is going away: the picture is dropped, and a model's pick still coming is dropped too. */
    fun close() {
        model.cancel()
        view.removeCallbacks(redrawLater)
        redrawPending = false
        view.closeMenu()
        picture = null
        art = ""
        inserted = false
        subject = null
        request = null
        note = null
        drawing = null
        remembers = false
    }

    /** The keyboard hid: a hot phone also unloads the model (#645). */
    fun keyboardHidden() = model.keyboardHidden()

    fun destroy() = model.close()

    fun applyTheme(theme: KeyboardTheme, keys: KeyboardStyle) =
        view.applyTheme(theme, keys)

    /** A fresh start for [app] with [look]; the keyboard takes the height the look asks for. */
    private fun start(app: String?, remember: Boolean, look: ArtChoices.Look) {
        close()
        this.app = app.takeIf { remember }
        target = app
        perApp = if (remember) choices.forApp(app) else ArtChoices.defaultsFor(app)
        this.look = look
        host.setTaller(look.taller)
    }

    private fun drawEmoji(emoji: String, found: DrawMe.Found) {
        val drawn = EmojiPicture.draw(emoji)
        logDrawn(if (drawn == null) DrawMe.Found.NONE else found)
        if (drawn == null) {
            // The phone's emoji font is older than the emoji.
            showNote(context.getString(R.string.panel_no_glyph, emoji))
            return
        }
        subject = emoji
        drawing = if (found == DrawMe.Found.MODEL) AiRun(Tool.DRAW_ME.label, remembers) else null
        picture = drawn
        note = null
        redraw()
    }

    private fun askModel(query: String) {
        showNote(context.getString(R.string.panel_draw_asking, query))
        model.ask(query, object : DrawMeModel.Listener {
            override fun onStatus(text: String) = view.showStatus(text)
            override fun onEmoji(emoji: String?) {
                if (emoji != null) drawEmoji(emoji, DrawMe.Found.MODEL) else noPicture(query, null)
            }
            override fun onError(message: String) = noPicture(query, message)
        })
    }

    /** Nothing to draw for [query]: says so, with words that work; [why] is the model's error, if any. */
    private fun noPicture(query: String, why: String?) {
        logDrawn(DrawMe.Found.NONE)
        val words = DrawMe.suggestions(query).joinToString(", ")
        showNote(context.getString(R.string.panel_draw_none, query, words) + why?.let { "\n\n$it" }.orEmpty())
    }

    private fun showNote(text: String) {
        picture = null
        note = text
        redraw()
    }

    private fun changeLook(next: ArtChoices.Look) {
        look = next
        // Nothing is remembered in a private (or unknown) field, the look included.
        if (app != null) choices.rememberLook(next)
        redraw()
    }

    private fun changePerApp(next: ArtChoices.PerApp) {
        perApp = next
        choices.rememberForApp(app, next)
        redraw()
    }

    /**
     * The width slider moved. While it is dragged ([done] false) the art is redrawn at most every
     * [SLIDE_REDRAW_MS] and nothing is kept; where it is let go is kept for the app and drawn at once.
     */
    private fun changeWidth(width: Int, done: Boolean) {
        if (!done) {
            perApp = perApp.copy(width = width)
            if (!redrawPending) {
                redrawPending = true
                view.postDelayed(redrawLater, SLIDE_REDRAW_MS)
            }
            return
        }
        view.removeCallbacks(redrawLater)
        redrawPending = false
        changePerApp(perApp.copy(width = width))
    }

    /** The Taller switch: the keyboard grows (or shrinks back) now, and the choice is kept like the look. */
    private fun changeTaller(on: Boolean) {
        look = look.copy(taller = on)
        if (app != null) choices.rememberLook(look)
        host.setTaller(on)
        DebugLog.event("art_taller", "on" to on)
    }

    private fun redraw() {
        view.setChoices(
            PictureArtPanelView.Choices(look.mode, perApp.width, look.invert, look.contrast, perApp.codeBlock, look.taller),
        )
        val image = picture
        art = if (image == null) "" else PictureArt.render(image, PictureArt.Options(look.mode, perApp.width, look.contrast, look.invert))
        inserted = false
        val waiting = note
        if (image == null && waiting != null) {
            view.showArt(waiting, hint = true)
            view.showStatus("")
        } else if (art.isEmpty()) {
            view.showArt(context.getString(R.string.panel_art_blank), hint = true)
            view.showStatus("")
        } else {
            val shown = output()
            view.showArt(shown)
            val status = ArtStatus.line(art, shown, perApp.codeBlock, look.mode, subject, ArtStatus.limits(target), context.resources)
            view.showStatus(status.text, warn = status.warn)
        }
        view.setActions(canUse = art.isNotEmpty())
        view.setReportable(drawing != null && art.isNotEmpty())
    }

    /**
     * Report this result (#676): Draw me's drawing. What was chosen for the words is the emoji; the
     * characters only draw it, so the emoji is the result's text. The words typed never go along.
     */
    private fun report() {
        val emoji = subject ?: return
        drawing?.let { host.report(it.result(emoji, remembers)) }
    }

    private fun copy() {
        if (art.isEmpty()) return
        val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("Picture art", output()))
        log("copy")
        view.showStatus(context.getString(R.string.panel_copied))
    }

    private fun insert() {
        if (art.isEmpty()) return
        if (inserted) {
            view.showStatus(context.getString(R.string.panel_already_in_field))
            return
        }
        val ic = host.inputConnection ?: return
        host.finishWord()
        ic.beginBatchEdit()
        try {
            val replaced = replaceRequest(ic)
            val before = ic.getTextBeforeCursor(1, 0)?.toString().orEmpty()
            val after = ic.getTextAfterCursor(1, 0)?.toString().orEmpty()
            ic.commitText(PictureArt.forField(art, perApp.codeBlock, before, after), 1)
            inserted = true
            log("insert")
            view.showStatus(context.getString(if (replaced) R.string.panel_put_over_words else R.string.panel_put_at_cursor))
        } finally {
            ic.endBatchEdit()
        }
    }

    /**
     * Deletes the "draw me" request typed before the cursor, once, if it is still there and nothing is
     * selected (a selection is replaced by the art anyway). True when it was deleted.
     */
    private fun replaceRequest(ic: InputConnection): Boolean {
        val typed = request ?: return false
        request = null
        if (!ic.getSelectedText(0).isNullOrEmpty()) return false
        val before = ic.getTextBeforeCursor(typed.length, 0)?.toString() ?: return false
        if (before != typed) return false
        ic.deleteSurroundingText(typed.length, 0)
        return true
    }

    /** The art as it goes in: in a code block when that is on. */
    private fun output(): String = if (perApp.codeBlock) PictureArt.codeBlock(art) else art

    /** Only how the art was made and how long it is, never the picture, the words typed or the art itself. */
    private fun log(action: String) = DebugLog.event(
        if (subject != null) "draw_me" else "picture_art",
        "action" to action, "mode" to look.mode.name, "width" to perApp.width, "codeBlock" to perApp.codeBlock,
        "chars" to output().length,
    )

    /** "Draw me": how the emoji was found (table, hints, model, typed or none), never the words typed. */
    private fun logDrawn(found: DrawMe.Found) = DebugLog.event(
        "draw_me", "found" to found.log, "mode" to look.mode.name, "width" to perApp.width,
    )

    private companion object {
        /** How often the art is redrawn at most while the width slider is dragged: about 20 times a second. */
        const val SLIDE_REDRAW_MS = 50L
    }
}
