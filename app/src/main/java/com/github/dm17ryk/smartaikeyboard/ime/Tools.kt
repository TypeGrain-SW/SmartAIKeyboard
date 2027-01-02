package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.llm.Style

/**
 * The keyboard's tools (#24, #80): all of them are in the tools panel (the grid button), and up to
 * [Tools.MAX_PINNED] are also pinned to the toolbar. There is no emoji button on the toolbar by default:
 * the keyboard has an emoji key. [ai] tools read the field's text; they are hidden in password fields
 * ([FieldPrivacy.offers]). All of them run on the phone. A tool with a [style] runs that Fix & style task at once, with no panel (#289).
 * [labelRes] is the translated label; [descriptionRes], when set, a longer content description (else the label is read).
 */
enum class Tool(
    val label: String,
    val icon: Int,
    val ai: Boolean = false,
    val style: Style? = null,
    private val labelRes: Int = 0,
    private val descriptionRes: Int = 0,
) {
    /** Fixes and styles on the on-device model (#133), which can also write the result in another language. */
    STYLE("Fix & style", R.drawable.ic_tb_ai, ai = true, labelRes = R.string.tool_style),
    /** The Translate panel (#149): From and To, Type, Copy and Use. */
    TRANSLATE("Translate", R.drawable.ic_tb_translate, ai = true, labelRes = R.string.tool_translate),
    /** Fix errors of Fix & style in one tap (#289), on the selection or the whole field, in its own language. */
    FIX_ERRORS(
        "Fix errors", R.drawable.ic_tb_fix_errors, ai = true, style = Style.FIX,
        labelRes = R.string.tool_fix_errors, descriptionRes = R.string.tool_fix_errors_desc,
    ),
    /** Punctuation of Fix & style in one tap (#289), as [FIX_ERRORS]. */
    PUNCTUATION(
        "Punctuation", R.drawable.ic_tb_punctuation, ai = true, style = Style.PUNCTUATION,
        labelRes = R.string.tool_punctuation, descriptionRes = R.string.tool_punctuation_desc,
    ),
    CLIPBOARD("Clipboard", R.drawable.ic_tb_clipboard, labelRes = R.string.tool_clipboard),
    EDIT("Edit text", R.drawable.ic_tb_edit, labelRes = R.string.tool_edit),
    LANGUAGE("Next language", R.drawable.ic_tb_language, labelRes = R.string.tool_language),
    EMOJI("Emoji", R.drawable.ic_tb_emoji, labelRes = R.string.tool_emoji),
    SETTINGS("Settings", R.drawable.ic_tb_settings, labelRes = R.string.tool_settings),
    /** Narrower keys at one side of the screen (#30); a second tap goes back to full width. */
    ONE_HANDED("One-handed", R.drawable.ic_tb_one_hand, labelRes = R.string.tool_one_handed),
    /** The keyboard's modes (#1123) as tiles in the tools panel: one is chosen for the way the screen is held. */
    KEYBOARD_MODE("Modes", R.drawable.ic_tb_keyboard_mode, labelRes = R.string.tool_keyboard_mode, descriptionRes = R.string.tool_keyboard_mode_desc),
    /**
     * Lens mode for low vision (#401), a switch: while it is on, touches on the keys move a magnifier's
     * focus instead of typing at once, and lifting types the key in focus.
     */
    LENS("Lens", R.drawable.ic_key_lens, labelRes = R.string.tool_lens, descriptionRes = R.string.tool_lens_desc),
    /** A picture from the photo picker drawn with characters (#217); the picture never leaves the phone. */
    PICTURE_ART("Picture to art", R.drawable.ic_tb_picture, labelRes = R.string.tool_picture_art),
    /**
     * "Draw me a rose" (#217): the word typed before the cursor (or selected) picks an emoji, drawn as art.
     * It reads the field's text, and the on-device model may pick the emoji, so it is an [ai] tool.
     */
    DRAW_ME("Draw me", R.drawable.ic_tb_draw, ai = true, labelRes = R.string.tool_draw_me),
    /** Incognito (#36): a switch, highlighted while on; nothing typed is learned or kept ([Incognito]). */
    INCOGNITO("Incognito", R.drawable.ic_tb_incognito, labelRes = R.string.tool_incognito),
    /** Voice typing (#53): the listening panel. Last, so that nobody's tools move; never in password fields ([FieldPrivacy.offers]). */
    VOICE("Voice typing", R.drawable.ic_mic_24, labelRes = R.string.tool_voice);

    /** Not offered in password fields: it reads the field's text, or speaks into it (#948). */
    val notForPasswords: Boolean get() = ai || this == VOICE

    /** Runs at once in one tap, without a panel (#289). */
    val oneTap: Boolean get() = style != null

    /** The label on its tile, in the phone's language when it has a translation. */
    fun title(context: Context): String = if (labelRes != 0) context.getString(labelRes) else label

    /** What a screen reader says for its button. */
    fun description(context: Context): String = if (descriptionRes != 0) context.getString(descriptionRes) else title(context)

    /** What a screen reader says for a switch tool's button ([Tools.SWITCHES]): its description and whether it is [on]. */
    fun switchDescription(context: Context, on: Boolean): String =
        context.getString(if (on) R.string.tool_switched_on_desc else R.string.tool_switch_off, description(context))
}

/** Which tools are pinned to the toolbar, as saved in the preferences (pure, so it can be tested). */
object Tools {
    /** Five since the pinned tools got narrower (#463); a narrow window shows as many as fit. */
    const val MAX_PINNED = 5
    /**
     * The bar holds five: the one-tap fixes (#289), and Clipboard (#463) at the end, so the cards are one
     * tap away (the clipboard chip pastes only the last copy). Next language is the space bar swipe;
     * Settings stays one tap away in the tools panel (More). Only "nothing saved" means this default: a row
     * the user changed is saved and kept as it is.
     */
    val DEFAULT_PINNED = listOf(Tool.STYLE, Tool.TRANSLATE, Tool.FIX_ERRORS, Tool.PUNCTUATION, Tool.CLIPBOARD)

    /** The default bar before #289, as an install that kept it has it saved. */
    val OLD_DEFAULT_PINNED = listOf(Tool.STYLE, Tool.TRANSLATE, Tool.CLIPBOARD, Tool.LANGUAGE)

    /**
     * The switch tools (#36, #401): a tap turns them on or off and the tool row stays open; the bar and the
     * tools panel mark the ones that are on and read out their state.
     */
    val SWITCHES = setOf(Tool.INCOGNITO, Tool.LENS)

    /** The switch tools that are on, for the bar and the tools panel to mark. */
    fun switchedOn(incognito: Boolean, lens: Boolean): Set<Tool> = buildSet {
        if (incognito) add(Tool.INCOGNITO)
        if (lens) add(Tool.LENS)
    }

    /** The version of the saved pins [migrate] brings them to. */
    const val PINS_VERSION = 2

    /** The saved pins ("STYLE,SETTINGS"), or the defaults when nothing is saved. Unknown names are dropped. */
    fun parse(saved: String?): List<Tool> {
        if (saved == null) return DEFAULT_PINNED
        return saved.split(',')
            .mapNotNull { name -> Tool.entries.firstOrNull { it.name == name.trim() } }
            .distinct()
            .take(MAX_PINNED)
    }

    fun format(pinned: List<Tool>) = pinned.joinToString(",") { it.name }

    /**
     * What to keep saved after the move to the #289 defaults, run once per install ([PINS_VERSION]):
     * a bar saved as the old defaults goes back to "nothing saved", so it gets the new defaults; any
     * other saved bar is the user's choice and stays as it is. Nothing saved stays nothing.
     */
    fun migrate(saved: String?): String? =
        if (saved != null && parse(saved) == OLD_DEFAULT_PINNED) null else saved

    /**
     * Pins [tool] at the end, or unpins it when it is pinned. A full bar stays as it is: the caller tells
     * the user to unpin one first.
     */
    fun toggle(pinned: List<Tool>, tool: Tool): List<Tool> = when {
        tool in pinned -> pinned - tool
        pinned.size >= MAX_PINNED -> pinned
        else -> pinned + tool
    }

    /**
     * Moves the pinned [tool] [by] places along the bar (-1: one place earlier), for Settings' Toolbar
     * buttons (#24). A tool that is not pinned, or a move past either end, leaves the bar as it is.
     */
    fun move(pinned: List<Tool>, tool: Tool, by: Int): List<Tool> {
        val from = pinned.indexOf(tool)
        val to = from + by
        if (from < 0 || to !in pinned.indices) return pinned
        return pinned.toMutableList().apply {
            removeAt(from)
            add(to, tool)
        }
    }

    /** The tools not pinned, in the tools panel's order: every [Tool], so a new tool is listed by itself. */
    fun unpinned(pinned: List<Tool>): List<Tool> = Tool.entries.filter { it !in pinned }
}
