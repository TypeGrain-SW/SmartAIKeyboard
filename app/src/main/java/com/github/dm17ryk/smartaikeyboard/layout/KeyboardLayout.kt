package com.github.dm17ryk.smartaikeyboard.layout

import android.content.Context
import android.util.Xml
import com.github.dm17ryk.smartaikeyboard.engine.pack.LanguageManifest
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.InputStream
import java.io.StringReader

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

/** A layout file that [KeyboardLoader.load] refuses: not the `<keyboard>` schema, or over its limits. */
class LayoutException(message: String) : Exception(message)

/**
 * Reads the `<keyboard>` layout schema: `<keyboard lang label name cased>` holding `<row>`s of
 * `<key l lp hint special currency>`. One reader for the app's compiled layouts (res/xml) and for a
 * layout file read as a stream (a language pack's layouts/<id>.xml, #476).
 */
object KeyboardLoader {
    /** A compiled layout of the app (res/xml), as written there. */
    fun load(context: Context, xmlResId: Int): KeyboardSpec = read(context.resources.getXml(xmlResId), strict = false)

    /** Largest layout file read as a stream; the app's own are under 4 KB. */
    const val MAX_LAYOUT_BYTES = 64 * 1024
    const val MAX_ROWS = 10
    const val MAX_KEYS_PER_ROW = 20

    private val TAGS = setOf("keyboard", "row", "key")
    private val KEYBOARD_ATTRIBUTES = setOf("lang", "label", "name", "cased")
    private val KEY_ATTRIBUTES = setOf("l", "lp", "hint", "special", "currency")
    private val SPECIALS = setOf("delete", "space", "enter", "abc")
    private val FLAGS = setOf("true", "false")

    /** A value the build reads as a resource reference ("@string/x", "?android:attr/y", "@null"), not as text ("@áàä"). */
    private val RESOURCE_REFERENCE = Regex("""[@?]\+?([A-Za-z0-9_.]+:)?[A-Za-z0-9_.]+/[A-Za-z0-9_.]+|@null|@empty""")

    /**
     * A layout file read as a stream, UTF-8 ([android.util.Xml.newPullParser], since resources.getXml
     * reads only compiled resources): a language pack's layouts/<id>.xml. It is read as the app's own
     * layouts are, but strictly, since it comes from outside the APK: no DOCTYPE or entities, only the
     * schema's elements and attributes and values, within [MAX_LAYOUT_BYTES], [MAX_ROWS] and
     * [MAX_KEYS_PER_ROW]. Throws [LayoutException] for a file it refuses. The caller closes [input].
     */
    fun load(input: InputStream): KeyboardSpec {
        val bytes = LanguageManifest.readAtMost(input, MAX_LAYOUT_BYTES)
            ?: throw LayoutException("the layout is over $MAX_LAYOUT_BYTES bytes")
        // A file in another encoding is refused, never read with replacement characters for its letters.
        val text = LanguageManifest.decodeUtf8(bytes) ?: throw LayoutException("the layout is not UTF-8")
        // Entities could expand without bound, and no layout needs a DTD: refuse both unread.
        if (text.contains("<!DOCTYPE", ignoreCase = true) || text.contains("<!ENTITY", ignoreCase = true)) {
            throw LayoutException("the layout has a DOCTYPE")
        }
        val parser = Xml.newPullParser()
        try {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(StringReader(text))
            return read(parser, strict = true)
        } catch (e: XmlPullParserException) {
            throw LayoutException("the layout is not XML: ${e.message}")
        }
    }

    /**
     * The layout [parser] reads. [strict] (a file from outside the APK) refuses what the schema does
     * not have, where the app's own files are read as written.
     */
    private fun read(parser: XmlPullParser, strict: Boolean): KeyboardSpec {
        val rows = mutableListOf<RowSpec>()
        var labelAttr: String? = null
        var nameAttr: String? = null
        var casedAttr: String? = null
        var langAttr: String? = null
        var rootRead = false

        var event = parser.eventType
        var currentRow: MutableList<KeySpec>? = null

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    if (strict) checkTag(parser, currentRow != null, rows.size)
                    when (parser.name) {
                        "keyboard" -> {
                            if (strict && rootRead) throw LayoutException("a second <keyboard>")
                            rootRead = true
                            // Читаем атрибуты языка из корневого тега
                            labelAttr = value(parser, "label", strict)
                            nameAttr  = value(parser, "name", strict)
                            casedAttr = value(parser, "cased", strict)
                            langAttr = value(parser, "lang", strict)
                        }
                        "row" -> {
                            currentRow = mutableListOf()
                        }
                        "key" -> {
                            val l  = value(parser, "l", strict) ?: ""
                            val lp = value(parser, "lp", strict)
                            val hint = value(parser, "hint", strict) != "false"
                            val special = value(parser, "special", strict)
                            val currency = value(parser, "currency", strict) == "true"
                            if (strict && currentRow != null && currentRow.size >= MAX_KEYS_PER_ROW) {
                                throw LayoutException("a row has more than $MAX_KEYS_PER_ROW keys")
                            }
                            currentRow?.add(KeySpec(label = l, longPress = lp, hint = hint, special = special, currency = currency))
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "row" && currentRow != null) {
                        if (strict && currentRow.isEmpty()) throw LayoutException("an empty row")
                        rows.add(RowSpec(keys = currentRow.toList()))
                        currentRow = null
                    }
                }
                XmlPullParser.TEXT -> if (strict && !parser.isWhitespace) throw LayoutException("text outside the attributes")
            }
            event = parser.next()
        }
        if (strict && rows.isEmpty()) throw LayoutException("no rows")
        return KeyboardSpec(
            rows = rows, label = labelAttr ?: "", name = nameAttr ?: "", cased = LetterCase.resolve(casedAttr, rows),
            lang = langAttr ?: "",
        )
    }

    /**
     * The attribute [name] of the tag at [parser]. A compiled layout's parser gives it as the build
     * (aapt2) made it; a file read as a stream gets the same treatment here ([unescape]), so one file
     * means the same either way.
     */
    private fun value(parser: XmlPullParser, name: String, strict: Boolean): String? =
        parser.getAttributeValue(null, name)?.let { if (strict) unescape(it) else it }

    /**
     * An attribute value as the build compiles it in res/xml: a backslash escapes the next character
     * ("\\" a backslash, "\@" and "\?" an @ or ? that does not start a resource reference), with
     * "\n", "\t" and "\uXXXX" as in Java. Quotes and spaces stay as written.
     */
    internal fun unescape(raw: String): String {
        if ('\\' !in raw) return raw
        val out = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i++]
            if (c != '\\' || i >= raw.length) {
                out.append(c)
                continue
            }
            when (val next = raw[i++]) {
                'n' -> out.append('\n')
                't' -> out.append('\t')
                'u' -> {
                    val hex = raw.substring(i, minOf(i + 4, raw.length))
                    val code = hex.takeIf { it.length == 4 }?.toIntOrNull(16) ?: throw LayoutException("a bad \\u escape in \"$raw\"")
                    out.append(code.toChar())
                    i += 4
                }
                else -> out.append(next)
            }
        }
        return out.toString()
    }

    /** Refuses a tag of a strictly read file that the schema does not have where it stands, or with values it does not take. */
    private fun checkTag(parser: XmlPullParser, inRow: Boolean, rowCount: Int) {
        val name = parser.name
        if (name !in TAGS) throw LayoutException("unknown element <$name>")
        val expectedDepth = when (name) {
            "keyboard" -> 1
            "row" -> 2
            else -> 3
        }
        if (parser.depth != expectedDepth || (name == "key") != inRow) throw LayoutException("<$name> out of place")
        if (name == "row" && rowCount >= MAX_ROWS) throw LayoutException("more than $MAX_ROWS rows")
        val allowed = when (name) {
            "keyboard" -> KEYBOARD_ATTRIBUTES
            "key" -> KEY_ATTRIBUTES
            else -> emptySet()
        }
        for (i in 0 until parser.attributeCount) {
            val attribute = parser.getAttributeName(i)
            val value = parser.getAttributeValue(i)
            if (attribute !in allowed) throw LayoutException("unknown attribute $attribute of <$name>")
            // In res/xml such a value is a resource reference, which a file read as a stream cannot have.
            if (RESOURCE_REFERENCE.matches(value)) {
                throw LayoutException("<$name $attribute=\"$value\"> reads as a resource reference: write \\${value[0]}")
            }
            val ok = when (attribute) {
                "lang" -> LanguageManifest.isLanguageId(value)
                "cased", "hint", "currency" -> value in FLAGS
                "special" -> value in SPECIALS
                "l" -> value.length <= 16
                "lp" -> value.isNotEmpty() && value.length <= 128
                else -> value.length <= 64
            }
            if (!ok) throw LayoutException("<$name $attribute=\"$value\"> is not a value it takes")
        }
        // A key types its label, or is a function key ([KeySpec.special]), whose label may be empty.
        if (name == "key" && parser.getAttributeValue(null, "l").isNullOrEmpty() && parser.getAttributeValue(null, "special") == null) {
            throw LayoutException("a <key> that types nothing")
        }
    }
}
