package com.github.dm17ryk.smartaikeyboard.layout

import android.content.Context
import org.xmlpull.v1.XmlPullParser

/**
 * One key: its [label] and the alternatives offered on a long press ([longPress]). Alternatives are
 * written either as one character each ("@áàä") or, when one of them is longer (an emoji, "gʹ"),
 * separated by spaces ("5 ⅚ ⅝"). The first one is shown in the corner of the key unless [hint] is false.
 */
data class KeySpec(
    val label: String,
    val longPress: String? = null,
    val hint: Boolean = true,
    /**
     * A function key in place of a character, on pages that place their own function keys (the
     * digit pads, #146): "delete", "space", "enter" or "abc". Null for a key that types [label].
     */
    val special: String? = null,
    /**
     * The page's currency key (#41, `currency="true"`): it shows the sign the Currency key setting picks,
     * and its long press keeps every sign written here ([CurrencyKey.applyTo]).
     */
    val currency: Boolean = false,
) {
    /** The long-press alternatives in order (empty when there are none). */
    val options: List<String> get() = parseOptions(longPress)

    /** What the corner of the key shows: the first alternative. */
    val hintText: String? get() = options.firstOrNull()?.takeIf { hint }

    companion object {
        private val WHITESPACE = Regex("""\s+""")

        fun parseOptions(raw: String?): List<String> {
            if (raw.isNullOrEmpty()) return emptyList()
            if (raw.any { it.isWhitespace() }) return raw.split(WHITESPACE).filter { it.isNotEmpty() }
            val out = ArrayList<String>()
            var i = 0
            while (i < raw.length) {
                val next = raw.offsetByCodePoints(i, 1)
                out += raw.substring(i, next)
                i = next
            }
            return out
        }
    }
}

data class RowSpec(val keys: List<KeySpec>)
data class KeyboardSpec(
    val rows: List<RowSpec>,
    val label: String = "",
    val name: String = "",
    /**
     * Whether the page's letters have case ([LetterCase.resolve]). False for symbol pages, whose capital
     * legends leave the keys as written (π stays π), and for scripts without capitals (Hebrew, Arabic),
     * whose letter page then shows no Shift (#272).
     */
    val cased: Boolean = true,
    /**
     * Whether [rows] start with a digit row, as every layout file does. False with the Number row setting
     * off (#387, [LargeKeysLayout]): all its rows are letter rows and the digits are on the top keys.
     */
    val digitRow: Boolean = true,
    /** Whether the letters are the large keys layout's four rows of wider keys ([LargeKeysLayout.reflow], #387). */
    val largeKeys: Boolean = false,
    /** The language a letter layout types: its BCP 47 id ("en"; the `lang` attribute, #476), not its [label]. Empty for other pages. */
    val lang: String = "",
) {
    /** The rows of letter keys: all rows but the digit row. */
    val letterRows: List<RowSpec> get() = if (digitRow) rows.drop(1) else rows
}

/** Whether a page's letters come in capital and small forms, which is what Shift is for. */
object LetterCase {

    /** Whether [text] holds a capital or small letter: Latin, Cyrillic and Greek do; Hebrew, Arabic and digits do not. */
    fun hasCase(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            when (Character.getType(cp)) {
                Character.UPPERCASE_LETTER.toInt(),
                Character.LOWERCASE_LETTER.toInt(),
                Character.TITLECASE_LETTER.toInt() -> return true
            }
            i += Character.charCount(cp)
        }
        return false
    }

    /** Whether any key of [rows] types a letter with case; long presses and function keys do not count. */
    fun of(rows: List<RowSpec>): Boolean = rows.any { row -> row.keys.any { it.special == null && hasCase(it.label) } }

    /**
     * A page's case: the layout file's `cased` attribute when it sets one (the symbol pages say "false",
     * so π stays π), otherwise what its keys type ([of]), so no file has to name its script.
     */
    fun resolve(attribute: String?, rows: List<RowSpec>): Boolean = attribute?.let { it != "false" } ?: of(rows)
}

object KeyboardLoader {
    fun load(context: Context, xmlResId: Int): KeyboardSpec {
        val rows = mutableListOf<RowSpec>()
        var labelAttr: String? = null
        var nameAttr: String? = null
        var casedAttr: String? = null
        var langAttr: String? = null

        val parser = context.resources.getXml(xmlResId)
        var event = parser.eventType
        var currentRow: MutableList<KeySpec>? = null

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "keyboard" -> {
                            // Читаем атрибуты языка из корневого тега
                            labelAttr = parser.getAttributeValue(null, "label")
                            nameAttr  = parser.getAttributeValue(null, "name")
                            casedAttr = parser.getAttributeValue(null, "cased")
                            langAttr = parser.getAttributeValue(null, "lang")
                        }
                        "row" -> {
                            currentRow = mutableListOf()
                        }
                        "key" -> {
                            val l  = parser.getAttributeValue(null, "l") ?: ""
                            val lp = parser.getAttributeValue(null, "lp")
                            val hint = parser.getAttributeValue(null, "hint") != "false"
                            val special = parser.getAttributeValue(null, "special")
                            val currency = parser.getAttributeValue(null, "currency") == "true"
                            currentRow?.add(KeySpec(label = l, longPress = lp, hint = hint, special = special, currency = currency))
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "row" && currentRow != null) {
                        rows.add(RowSpec(keys = currentRow.toList()))
                        currentRow = null
                    }
                }
            }
            event = parser.next()
        }
        return KeyboardSpec(
            rows = rows, label = labelAttr ?: "", name = nameAttr ?: "", cased = LetterCase.resolve(casedAttr, rows),
            lang = langAttr ?: "",
        )
    }
}
