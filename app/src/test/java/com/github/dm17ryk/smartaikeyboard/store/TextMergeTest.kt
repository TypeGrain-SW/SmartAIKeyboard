package com.github.dm17ryk.smartaikeyboard.store

import com.github.dm17ryk.smartaikeyboard.engine.LearnedWords
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.RemovedReason
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.WordSource
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The merge of a text file a build without the store wrote after its language moved in (#736): a
 * deletion wins over learning from either side, a word added by hand comes back, the rest is merged.
 */
class TextMergeTest {
    /** The store's words: learned before the user went back to a build without the store. */
    private fun stored() = LearnedWords().apply {
        add("ёлка", WordSource.TYPED, 10L, count = 3)
        add("мама", WordSource.HAND, 20L)
        add("пёс", WordSource.TYPED, 30L)
        add("кот", WordSource.TYPED, 40L)
        remove("кот", RemovedReason.CLEANUP, 50L)
        add("собака", WordSource.TYPED, 41L)
        remove("собака", RemovedReason.DELETED, 51L)
        add("превед", WordSource.UNDO, 42L)
        rename("превед", "пёсик", 52L) // "превед" on the Removed list, noted "пёсик"
    }

    /** What that build learned and deleted, from an empty start. */
    private fun later() = LearnedWords().apply {
        add("ёлка", WordSource.PICKED, 100L, count = 2)
        add("кот", WordSource.TYPED, 110L) // removed in the store: stays removed
        add("собака", WordSource.HAND, 120L) // removed in the store, added again by hand: comes back
        add("новое", WordSource.TYPED, 130L)
        add("Пес", WordSource.TYPED, 140L)
        forget("пес", 150L) // deleted there: every form goes from the store
        add("пёсик", WordSource.TYPED, 160L)
        remove("пёсик", RemovedReason.DELETED, 170L)
    }

    @Test
    fun `words are merged, a deletion wins from either side, a word added by hand comes back`() {
        val merged = TextMerge.words(stored(), later())
        val w = merged.words

        assertEquals(listOf("пес", "пёсик"), merged.deleted)
        assertEquals(listOf("ёлка", "мама", "собака", "новое"), w.entries().map { it.word })
        val elka = w.get("ёлка")!!
        assertEquals("counts added", 5, elka.count)
        assertEquals("the newer row's source", WordSource.PICKED, elka.source)
        assertEquals("the first use", 10L, elka.added)
        assertEquals("the last use", 100L, elka.lastUsed)
        assertEquals(WordSource.HAND, w.get("собака")!!.source)

        assertFalse("пёс" in w)
        assertFalse("кот" in w)
        // The store's "пёс" is a form of the "пес" deleted there: on the Removed list as deleted then.
        assertEquals(listOf("кот", "превед", "пёс", "пес", "пёсик"), w.removedEntries().map { it.word })
        val pyos = w.removedEntries().single { it.word == "пёс" }
        assertEquals(RemovedReason.DELETED, pyos.reason)
        assertEquals(150L, pyos.removedAt)
        assertNull("a note naming a deleted word goes", w.removedEntries().single { it.word == "превед" }.note)
    }

    @Test
    fun `the later removal of a word wins, and the oldest removals go past the limit`() {
        val stored = LearnedWords().apply {
            add("кот", WordSource.TYPED, 1L)
            remove("кот", RemovedReason.CLEANUP, 5L)
            for (i in 0 until LearnedWords.MAX_REMOVED) {
                add("с$i", WordSource.TYPED, 1L)
                remove("с$i", RemovedReason.CLEANUP, 10L + i)
            }
        }
        val later = LearnedWords().apply {
            add("кот", WordSource.TYPED, 2_000L)
            remove("кот", RemovedReason.DELETED, 3_000L)
        }
        val removed = TextMerge.words(stored, later).words.removedEntries()
        assertEquals(LearnedWords.MAX_REMOVED, removed.size)
        assertEquals("кот", removed.last().word)
        assertEquals(RemovedReason.DELETED, removed.last().reason)
        assertEquals("с1", removed.first().word)
    }

    private fun storedModel() = PersonalModel("ru").apply {
        learnWord(null, "ёлка")
        learnWord("зелёная", "ёлка")
        learnFix("ёлак", "ёлка")
        learnTouch('а', Touch(0.1f, -0.2f))
        learnPhrase("наша ёлка")
    }

    /** That build's model: it learned "кот", which the store's Removed list holds. */
    private fun laterModel() = PersonalModel("ru").apply {
        learnWord(null, "ёлка")
        learnWord("зелёная", "ёлка")
        learnWord(null, "кот")
        learnWord("мой", "кот")
        learnFix("ёлак", "ёлка")
        learnFix("кто", "кот")
        learnKeptOverCorrection("кот")
        learnPhrase("мой кот")
        learnPhrase("наша ёлка")
        learnTouch('а', Touch(0.3f, 0.1f))
        learnTouch('б', Touch(-0.3f, 0.4f), large = true)
        learnRejectedCorrection()
    }

    private fun PersonalModel.table(): Map<Pair<Char, String>, DoubleArray> = entries().associate { (it.tag to it.key) to it.values }

    @Test
    fun `the model's counts and touches are added, the file's boldness kept, a removed word's learning dropped`() {
        val merged = TextMerge.model("ru", storedModel(), laterModel(), listOf("кот")).table()

        val stored = storedModel().table()
        val later = laterModel().apply { forgetWord("кот") }.table()
        for (key in stored.keys + later.keys) {
            val expected = when {
                key.first == PersonalModel.BOLDNESS -> later.getValue(key)
                key !in later -> stored.getValue(key)
                key !in stored -> later.getValue(key)
                else -> DoubleArray(stored.getValue(key).size) { stored.getValue(key)[it] + later.getValue(key)[it] }
            }
            assertArrayEquals("$key", expected, merged[key], 1e-9)
        }
        assertEquals(stored.keys + later.keys, merged.keys)

        assertEquals(-0.3, merged.getValue(PersonalModel.BOLDNESS to "")[0], 1e-9)
        assertTrue(merged.keys.none { "кот" in it.second })
        // The confusions "кто" -> "кот" added went with it.
        assertTrue(merged.keys.none { it.first == PersonalModel.CONFUSION && it.second in setOf("то", "от") })
        assertEquals(2.0, merged.getValue(PersonalModel.FIX to "ёлак\tёлка")[0], 1e-9)
    }

    @Test
    fun `a model with nothing removed is a plain sum`() {
        val merged = TextMerge.model("ru", storedModel(), laterModel(), emptyList()).table()
        assertEquals(1.0, merged.getValue(PersonalModel.FIX to "кто\tкот")[0], 1e-9)
        assertEquals(2.0, merged.getValue(PersonalModel.PHRASE to "наша ёлка")[0], 1e-9)
    }

    /** [word] as one side holds it. */
    private fun side(word: String, source: WordSource, at: Long, kept: Boolean = false) = LearnedWords().apply {
        add(word, source, at)
        if (kept) setKept(word, true)
    }

    @Test
    fun `a source the user insisted on wins over one learned by use, whatever the last use (#750)`() {
        for (insisted in listOf(WordSource.EDITED, WordSource.UNDO, WordSource.PICKED, WordSource.HAND)) {
            for (byUse in listOf(WordSource.TYPED, WordSource.UNKNOWN)) {
                for (inStore in listOf(true, false)) for (usedLater in listOf(true, false)) {
                    val own = side("ёлка", insisted, if (usedLater) 10L else 100L)
                    val used = side("ёлка", byUse, if (usedLater) 100L else 10L)
                    val merged = (if (inStore) TextMerge.words(own, used) else TextMerge.words(used, own)).words.get("ёлка")!!
                    val label = "$insisted over $byUse, inStore=$inStore usedLater=$usedLater"
                    assertEquals(label, insisted, merged.source)
                    assertEquals(label, 2, merged.count)
                    assertEquals(label, 10L, merged.added)
                    assertEquals(label, 100L, merged.lastUsed)
                }
            }
        }
        // Two the user insisted on: the newer one's.
        assertEquals(WordSource.UNDO, TextMerge.words(side("ёлка", WordSource.HAND, 10L), side("ёлка", WordSource.UNDO, 100L)).words.get("ёлка")!!.source)
    }

    @Test
    fun `a word the user checked on either side stays checked (#750)`() {
        for (keptInStore in listOf(true, false)) {
            val merged = TextMerge.words(
                side("ёлка", WordSource.TYPED, 10L, kept = keptInStore),
                side("ёлка", WordSource.TYPED, 100L, kept = !keptInStore),
            )
            assertTrue("keptInStore=$keptInStore", merged.words.get("ёлка")!!.kept)
        }
    }

    @Test
    fun `a word added by hand after the file's deletion of it stays, any other goes (#750)`() {
        fun file() = LearnedWords().apply {
            add("елка", WordSource.TYPED, 100L)
            forget("елка", 150L)
        }
        // Any form of it: the user added "ёлка", the file deleted "елка".
        val added = TextMerge.words(side("ёлка", WordSource.HAND, 200L), file())
        assertEquals(WordSource.HAND, added.words.get("ёлка")?.source)
        assertEquals(emptyList<String>(), added.deleted)

        for (stored in listOf(side("ёлка", WordSource.HAND, 120L), side("ёлка", WordSource.TYPED, 200L))) {
            val merged = TextMerge.words(stored, file())
            assertFalse("ёлка" in merged.words)
            assertTrue(merged.words.isRemoved("ёлка"))
            assertEquals(listOf("елка"), merged.deleted)
        }
    }

    /** The file of an older build that deleted "елка" at 150. */
    private fun deletedAt150() = LearnedWords().apply {
        add("елка", WordSource.TYPED, 100L)
        forget("елка", 150L)
    }

    @Test
    fun `a word learned by use, then added by hand after the file's deletion, stays (#750)`() {
        for (byUse in listOf(WordSource.TYPED, WordSource.UNKNOWN)) for ((at, stays) in listOf(200L to true, 120L to false)) {
            // As the Learned words page adds a word that is there already.
            val stored = side("ёлка", byUse, 100L).apply {
                assertTrue(add("ёлка", WordSource.HAND, at) || insist("ёлка", WordSource.HAND, at))
            }
            assertEquals("$byUse, by hand at $at", stays, "ёлка" in TextMerge.words(stored, deletedAt150()).words)
        }
    }

    /** Only a word added by hand comes back over a deletion: the keyboard's own learning, an undo and a pick too, never does. */
    @Test
    fun `a word undone, picked or edited in the text stays deleted, as when the deletion is known (#750)`() {
        for (source in listOf(WordSource.EDITED, WordSource.UNDO, WordSource.PICKED)) {
            assertFalse("the list itself: $source", deletedAt150().add("елка", source, 200L))
            val stored = side("ёлка", WordSource.TYPED, 100L).apply { assertTrue(insist("ёлка", source, 200L, inUse = true)) }
            assertFalse("the merge: $source", "ёлка" in TextMerge.words(stored, deletedAt150()).words)
        }
    }

    @Test
    fun `a word the user edited another into after the file's deletion of it stays (#750)`() {
        for ((at, stays) in listOf(200L to true, 120L to false)) {
            val stored = side("ёлкк", WordSource.TYPED, 100L).apply { assertTrue(rename("ёлкк", "ёлка", at)) }
            val merged = TextMerge.words(stored, deletedAt150())
            assertEquals("edited at $at", stays, "ёлка" in merged.words)
            assertEquals(if (stays) emptyList<String>() else listOf("елка"), merged.deleted)
        }
    }
}
