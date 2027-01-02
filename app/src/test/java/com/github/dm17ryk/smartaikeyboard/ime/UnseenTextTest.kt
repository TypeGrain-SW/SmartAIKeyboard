package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.AppSources
import com.github.dm17ryk.smartaikeyboard.debug.DebugLog
import com.github.dm17ryk.smartaikeyboard.engine.BigramModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the log tells of a field that held text when it was opened (the review of #1242). */
class UnseenTextTest {
    private val unseen = UnseenText()

    private fun word(typed: String, context: String?) = listOf<Pair<String, Any?>>("typed" to typed, "len" to typed.length, "context" to context, "committed" to typed)

    private fun shown(event: String, fields: List<Pair<String, Any?>>, began: String? = null) = unseen.shown(event, fields, began).toMap()

    @Test
    fun `before voice typing was used nothing is hidden, nor looked at`() {
        unseen.fieldStarted(watches = false) { error("not asked") }
        unseen.goesOn { error("not asked") }
        val fields = word("cat", "secret")
        assertEquals(fields, unseen.shown("word", fields, "ca"))
        assertFalse(unseen.holds)
    }

    @Test
    fun `a field opened empty is logged as ever`() {
        unseen.fieldStarted(watches = true) { false }
        shown("word", word("the", null))
        val fields = word("cat", "the")
        assertEquals(fields, unseen.shown("word", fields, null))
        assertFalse(unseen.holds)
    }

    @Test
    fun `in a field with text the words typed there are shown, those around them are not`() {
        unseen.fieldStarted(watches = true) { true }
        assertTrue(unseen.holds)
        val first = shown("word", word("cat", "secret"))
        assertEquals(listOf("cat", "cat", "******", 3), listOf(first["typed"], first["committed"], first["context"], first["len"]))
        assertEquals("typed here before", "cat", shown("word", word("dog", "cat"))["context"])
        assertEquals(BigramModel.START, shown("word", word("Dog", BigramModel.START))["context"])
    }

    @Test
    fun `a word of the field that is changed by hand, tapped or offered for shows nothing`() {
        unseen.fieldStarted(watches = true) { true }
        assertEquals("******", shown("pick_up", listOf("word" to "secret", "undone" to false))["word"])
        val offered = shown("suggest", listOf("word" to "secrets", "shown" to listOf("secrets", "secret")), began = "secret")
        assertEquals("*******", offered["word"])
        assertEquals(listOf("*******", "******"), offered["shown"])
        assertEquals("*******", shown("word", word("secrets", null), began = "secret")["typed"])
        assertEquals("******", shown("cursor_word", listOf("word" to "secret", "context" to null, "shown" to listOf("secret")))["word"])
        // Nor is it taken for a typed one after that.
        unseen.finished("secrets", "secrets")
        assertEquals("*******", shown("word", word("dog", "secrets"))["context"])
    }

    @Test
    fun `a word typed here and picked up again is shown`() {
        unseen.fieldStarted(watches = true) { true }
        shown("word", word("cat", null))
        assertEquals("cat", shown("pick_up", listOf("word" to "cat"))["word"])
        assertEquals("car", shown("word", word("car", null), began = "cat")["typed"])
    }

    @Test
    fun `a word joined with one of the field shows neither`() {
        unseen.fieldStarted(watches = true) { true }
        val parts = shown("merge", listOf("parts" to listOf("sec", "ret"), "merged" to "secret"))
        assertEquals(listOf("***", "***"), parts["parts"])
        assertEquals("******", parts["merged"])
        shown("word", word("foot", null))
        assertEquals("football", shown("merge", listOf("parts" to listOf("foot", "ball"), "merged" to "football"))["merged"])
    }

    @Test
    fun `what is learned by comparing with the field is shown only of typed words, also when it comes late`() {
        unseen.fieldStarted(watches = true) { true }
        shown("word", word("teh", null))
        fun learned(final: String) = shown("learn_fix", listOf("typed" to "teh", "committed" to "teh", "final" to final))["final"]
        assertEquals("******", learned("secret"))
        shown("word", word("the", null))
        assertEquals("the", learned("the"))
        unseen.fieldStarted(watches = true) { false }
        assertEquals("the", learned("the"))
        assertEquals("******", learned("secret"))
    }

    @Test
    fun `a field that goes on with other text holds it, one with the typed words does not`() {
        unseen.fieldStarted(watches = true) { false }
        shown("word", word("Hello", null))
        unseen.goesOn("wor") { "Hello, wor" }
        assertFalse(unseen.holds)
        unseen.goesOn { "Hello secret" }
        assertTrue(unseen.holds)
        unseen.emptied()
        assertFalse(unseen.holds)
        unseen.goesOn { null }
        assertTrue("not known", unseen.holds)
    }

    @Test
    fun `text pasted into a field opened empty is stars, also where the field is logged`() {
        unseen.fieldStarted(watches = true) { false }
        shown("word", word("My", null))
        assertEquals("My ******, My do", unseen.text("My secret, My do", "do", null))
        assertEquals("nor one joined with it", "My *********", unseen.text("My secretdog", "secretdog", "secret"))
        assertEquals("******", shown("cursor_word", listOf("word" to "secret", "context" to "My"))["word"])
        assertEquals("******", shown("word", word("dog", "secret"))["context"])
        assertEquals("******", shown("learn_fix", listOf("typed" to "My", "committed" to "My", "final" to "secret"))["final"])
        assertEquals("an address is hidden whole", "****************", unseen.text("My@secret.exampl", "", null))
        unseen.fieldStarted(watches = false) { error("not asked") }
        assertEquals("as ever without voice typing", "My secret", unseen.text("My secret", "", null))
    }

    @Test
    fun `two words typed here and joined are typed`() {
        unseen.fieldStarted(watches = true) { false }
        shown("word", word("foot", null))
        shown("merge", listOf("parts" to listOf("foot", "ball"), "merged" to "football"))
        unseen.finished("foot ball", "football")
        assertEquals("football", unseen.text("football", "", null))
    }

    /** An event that holds [OLD], a word that was in the field before, as [typing] says also [NEW], the word being typed, or just finished. */
    private class Told(val event: String, vararg val fields: Pair<String, Any?>, val typing: Boolean = false)

    private val ofOlderWords = listOf(
        Told("word", "typed" to OLD, "context" to OLD, "committed" to "$OLD-x", "late" to "fixed"),
        Told("pick_up", "word" to OLD, "undone" to false),
        Told("cursor_word", "word" to OLD, "context" to OLD, "shown" to listOf("${OLD}s", OLD)),
        Told("cursor_pick", "typed" to OLD, "picked" to "${OLD}s"),
        Told("recheck", "typed" to OLD, "committed" to "${OLD}s", "next" to NEW, "context" to OLD, "made" to true),
        Told("recheck", "typed" to OLD, "committed" to "${OLD}s", "made" to false),
        Told("split_back", "typed" to OLD, "split" to "sec ret", "next" to NEW, "context" to OLD, "made" to true),
        Told("split_back", "typed" to OLD, "split" to "sec ret", "next" to NEW, "context" to null, "made" to false),
        Told("undo", "committed" to "${OLD}s", "restored" to OLD, "learnsIfKept" to OLD),
        Told("undo", "committed" to "sec ret $NEW", "restored" to "$NEW $OLD", "learnsIfKept" to OLD),
        Told("undo_kept", "restored" to OLD, "learned" to OLD),
        Told("learn_undo", "restored" to OLD, "learned" to OLD),
        Told("learn_revert", "typed" to OLD, "corrected" to "${OLD}s"),
        Told("learn_fix", "typed" to OLD, "committed" to "${OLD}s", "final" to OLD),
        Told("learn_word", "word" to OLD),
        Told("learn_capital", "word" to OLD),
        Told("merge", "parts" to listOf(OLD, NEW), "merged" to "$OLD$NEW", "context" to OLD, typing = true),
        Told("merge", "parts" to listOf(OLD, "12"), "merged" to "${OLD}12", typing = true),
        Told("dash_join", "typed" to "$OLD\u2013$NEW", "joined" to "$OLD-$NEW", typing = true),
        Told("dash_join", "typed" to "$OLD\u201312", "joined" to "$OLD-12", typing = true),
        Told("contraction", "typed" to "$OLD'$NEW", "committed" to "$OLD'$NEW", typing = true),
        Told("contraction", "typed" to "$OLD'", "committed" to "${OLD}s'", typing = true),
        Told("an event to come", "typed" to OLD, "committed" to OLD),
    )

    private val ofTheWordTyped = listOf(
        Told("word", "typed" to OLD, "unmixed" to OLD, "committed" to OLD, "candidates" to listOf(listOf(OLD, "KNOWN", 1.0))),
        Told("suggest", "word" to OLD, "shown" to listOf(OLD), "auto" to OLD, "phrase" to OLD),
        Told("pick", "typed" to OLD, "picked" to OLD),
        Told("phrase", "typed" to OLD, "phrase" to OLD),
        Told("emoji", "typed" to OLD, "emoji" to "x"),
        Told("emoji_code", "typed" to OLD, "emoji" to "x"),
    )

    /** Where the log would tell the word that was not typed: in [told] itself, or in the text after it. */
    private fun leaks(told: Told, began: String?): List<String> {
        val log = unseen.shown(told.event, told.fields.toList(), began).toString()
        // The learner's journal tells of the change as well.
        unseen.finished(OLD, "sec ret")
        val text = unseen.text("$OLD sec ret ${OLD}s $OLD$NEW", "", null).toString()
        if (told.fields.any { it.first == "next" }) assertTrue("${told.event}: $log", "(next, $NEW)" in log)
        return listOfNotNull("${told.event} $log".takeIf { "sec" in log }, "text after ${told.event}: $text".takeIf { "sec" in text })
    }

    @Test
    fun `a pasted word is in no event, and in no text after it`() {
        val leaks = (ofOlderWords + ofTheWordTyped).flatMap { told ->
            unseen.fieldStarted(watches = true) { false }
            unseen.fieldStarted(watches = true) { false } // what was typed before is forgotten
            if (!told.typing) shown("word", word(NEW, null))
            leaks(told, began = OLD.takeIf { told in ofTheWordTyped })
        }
        assertEquals("", leaks.joinToString("\n"))
    }

    @Test
    fun `a word typed by hand is in every event`() {
        for (told in ofOlderWords) {
            unseen.fieldStarted(watches = true) { false }
            shown("word", word(OLD, null))
            if (!told.typing) shown("word", word(NEW, null))
            assertEquals(told.event, told.fields.toList(), unseen.shown(told.event, told.fields.toList(), null))
        }
        for (told in ofTheWordTyped) {
            unseen.fieldStarted(watches = true) { false }
            unseen.fieldStarted(watches = true) { false }
            assertEquals(told.event, told.fields.toList(), unseen.shown(told.event, told.fields.toList(), null))
        }
    }

    /** A new event belongs into one of the lists above, or here when it holds no word. */
    @Test
    fun `every event of the keyboard is looked at`() {
        val wordless = setOf(
            "address_dropped", "colon_unglue", "corrector_ready", "emoticon", "learn_pick_skipped", "punct_glue", "space_after_punct", "word_deferred",
            "name_lowered", "address_kept",
        )
        val call = Regex("""\b(?:trace|logEvent|unseen\.shown)\(\s*(?:if \(\w+\) "(\w+)" else )?"(\w+)"""")
        val events = AppSources.files().filter { it.name in setOf("AutocorrectSession.kt", "FinalEditLearner.kt", "LlmKeyboardService.kt") }
            .flatMap { file -> call.findAll(file.readText()).flatMap { it.groupValues.drop(1) } }.filter { it != "" }.toSet()
        assertEquals((ofOlderWords + ofTheWordTyped).map { it.event }.toSet() - "an event to come" + wordless, events)
        val told = (ofOlderWords + ofTheWordTyped).flatMap { it.fields.toList() }.map { it.first }.toSet()
        assertEquals("every field with words", emptySet<String>(), DebugLog.WORD_FIELDS + DebugLog.CONTEXT_FIELDS - told)
    }

    /** They go by another way than letters, and the log has stars for every digit anyway. */
    @Test
    fun `numbers do not stop the log of a field`() {
        unseen.fieldStarted(watches = true) { false }
        shown("word", word("room", null))
        unseen.goesOn { "room 12 " }
        assertFalse(unseen.holds)
        unseen.goesOn { "room 12b" }
        assertTrue(unseen.holds)
    }

    @Test
    fun `a long text without a space is not an empty field`() {
        val long = "a".repeat(300)
        assertEquals(null, VoiceSpot("", "", long.take(CursorText.AFTER_WINDOW)).words)
        assertEquals(null, VoiceSpot(long.take(CursorText.BEFORE_WINDOW), "", "").words)
        assertEquals("", VoiceSpot("", "", "").words)
        assertEquals("one two", VoiceSpot("one ", "", "two").words)
    }

    @Test
    fun `a word left without an event is typed, one made from a pasted word is not`() {
        unseen.fieldStarted(watches = true) { false }
        unseen.typed("world", began = null)
        unseen.typed("secrets", began = "secret")
        unseen.typed("worlds", began = "world")
        assertEquals("world worlds ******* ******", unseen.text("world worlds secrets secret", "", null))
    }

    private companion object {
        const val OLD = "secret"
        const val NEW = "zeal"
    }
}
