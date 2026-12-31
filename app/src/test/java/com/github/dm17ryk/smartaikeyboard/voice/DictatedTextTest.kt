package com.github.dm17ryk.smartaikeyboard.voice

import android.text.InputType
import com.github.dm17ryk.smartaikeyboard.engine.Casing
import org.junit.Assert.assertEquals
import org.junit.Test

/** How a dictated segment is written into the text (#947): spaces, capitals, names, the final period. */
class DictatedTextTest {
    private val sentences = DictatedText.Field(InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)

    /** A dictionary with one name, one name that needs a cue, and some ordinary words. */
    private val words = object : DictatedText.Words {
        override fun name(word: String, previous: String?) = when (word) {
            "anna" -> "Anna"
            "youtube" -> "YouTube"
            "rose" -> if (previous == "hi") "Rose" else null
            else -> null
        }

        override fun ordinary(word: String) = word in setOf("hello", "we", "it", "rose", "go", "haus", "привет")
    }

    private fun fit(segment: String, before: String = "", after: String = "", field: DictatedText.Field = sentences, whole: Boolean = true) =
        DictatedText.fit(segment, before, whole, after, field, words)

    @Test
    fun `at the start of the field`() {
        assertEquals("Hello world", fit("hello world"))
        assertEquals("Hello world.", fit(" Hello  world. "))
        assertEquals("", fit("  "))
    }

    @Test
    fun `after text, a space and the case the sentence asks for`() {
        assertEquals(" Hello.", fit("hello.", before = "One."))
        assertEquals("Hello.", fit("hello.", before = "One. "))
        assertEquals("Hello", fit("hello", before = "One\n"))
        assertEquals(" hello", fit("Hello", before = "I said"))
        assertEquals("hello", fit("Hello", before = "I said "))
        assertEquals(" привет", fit("Привет", before = "и"))
    }

    @Test
    fun `a capital that is not only the utterance's stays`() {
        assertEquals(" Anna called", fit("Anna called", before = "then"))
        assertEquals(" I think", fit("I think", before = "then"))
        assertEquals(" I'm here", fit("I'm here", before = "then"))
        assertEquals(" NASA", fit("NASA", before = "then"))
        assertEquals(" Zorblax", fit("Zorblax", before = "then")) // not known: maybe a name
        assertEquals(" Haus", fit("Haus", before = "das", field = sentences.copy(nounCapitals = true)))
    }

    @Test
    fun `names get their capitals, one that is a word too only after its cue`() {
        assertEquals("We saw Anna on YouTube", fit("we saw anna on youtube"))
        assertEquals("Hi Rose, a rose", fit("hi rose, a rose"))
        assertEquals(" Rose", fit("rose", before = "hi"))
        assertEquals("Hi, rose", fit("hi, rose"))
    }

    @Test
    fun `marks and brackets around the cursor`() {
        assertEquals(", and so on", fit(", and so on", before = "One"))
        assertEquals("Hello", fit("hello", before = "("))
        assertEquals("hello", fit("Hello", before = "we (", after = ")"))
        assertEquals("hello", fit("Hello", before = "we said \"", after = "\""))
        assertEquals(" Hello", fit("hello", before = "\"One.\""))
    }

    @Test
    fun `in the middle of a sentence`() {
        assertEquals("we go ", fit("We go.", before = "then ", after = "home"))
        assertEquals("we go", fit("We go.", before = "then ", after = " home"))
        assertEquals("we go", fit("We go.", before = "then ", after = "."))
        assertEquals("We go. ", fit("We go.", before = "Then. ", after = "Home"))
        assertEquals("at 5 p.m.", fit("at 5 p.m.", before = "then ", after = " or later"))
        assertEquals("wait...", fit("wait...", before = "then ", after = " or later"))
    }

    @Test
    fun `a word is not split without spaces`() {
        assertEquals(" we ", fit("we", before = "o", after = "k"))
    }

    @Test
    fun `scripts without spaces between words`() {
        assertEquals("世界", fit("世界", before = "你好"))
        assertEquals("世界。", fit("世界。", before = "你好，"))
        assertEquals("โลก", fit("โลก", before = "สวัสดี"))
    }

    @Test
    fun `Hebrew has no capitals`() {
        assertEquals(" שלום עולם.", fit("שלום עולם.", before = "אמר"))
        assertEquals("שלום", fit("שלום."  , before = "", after = ", עולם"))
    }

    @Test
    fun `the field's own capitals`() {
        assertEquals("HELLO ANNA", fit("hello anna", field = DictatedText.Field(InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)))
        assertEquals("Hello Big World", fit("hello big world", field = DictatedText.Field(InputType.TYPE_TEXT_FLAG_CAP_WORDS)))
        assertEquals("hello Anna", fit("hello anna", field = DictatedText.Field(0)))
        assertEquals("Hello", fit("Hello", before = "we ", field = DictatedText.Field(0)))
    }

    /** The first capital was put in by the plain rule: "Istanbul" (#1110). */
    @Test
    fun `Turkish and Azerbaijani have their own capitals of i`() {
        val turkish = object : DictatedText.Words {
            override fun name(word: String, previous: String?) = if (word == "istanbul") "İstanbul" else null
            override fun ordinary(word: String) = word in setOf("ışık", "iyi")
        }
        for (lang in listOf("tr", "tr-TR", "az")) {
            val field = sentences.copy(casing = Casing.of(lang))
            fun fit(segment: String, before: String = "", field: DictatedText.Field, words: DictatedText.Words = DictatedText.Words.NONE) =
                DictatedText.fit(segment, before, true, "", field, words)
            assertEquals("İstanbul güzel", fit("istanbul güzel", field = field))
            assertEquals("Işık var", fit("ışık var", field = field))
            assertEquals(" güzel İstanbul", fit("güzel istanbul", "Çok", field, turkish))
            assertEquals(" ışık", fit("Işık", "çok", field, turkish))
            assertEquals(" iyi", fit("İyi", "çok", field, turkish))
            assertEquals("İYİ IŞIK", fit("iyi ışık", field = field.copy(caps = InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)))
            assertEquals("İyi Işık", fit("iyi ışık", field = field.copy(caps = InputType.TYPE_TEXT_FLAG_CAP_WORDS)))
        }
        for (lang in listOf("en", "ru", "he")) {
            assertEquals("Istanbul is big", fit("istanbul is big", field = sentences.copy(casing = Casing.of(lang))))
            assertEquals("Иду", fit("иду", field = sentences.copy(casing = Casing.of(lang))))
        }
    }

    @Test
    fun `an address or a number is left as heard`() {
        val address = DictatedText.Field(caps = 0, prose = false)
        assertEquals("weather in anna.", fit("weather in anna.", field = address))
        assertEquals(" in Paris", fit("in Paris", before = "weather", field = address))
    }

    @Test
    fun `text that may go on before what was read decides nothing`() {
        assertEquals("hello", fit("hello", before = "  ", whole = false))
        assertEquals("5 we", fit("5 we", before = ""))
    }
}
