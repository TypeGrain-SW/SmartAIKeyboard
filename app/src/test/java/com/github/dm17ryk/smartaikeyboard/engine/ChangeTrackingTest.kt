package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The keys [PersonalModel] and [LearnedWords] note changed for the personal store's next save (#727). */
class ChangeTrackingTest {
    private fun key(tag: Char, key: String) = PersonalModel.Key(tag, key)

    @Test
    fun `a model read back has nothing to save, and each change notes its keys`() {
        val model = PersonalModel.fromEntries("ru", PersonalModel("ru").apply { learnWord(null, "кот") }.entries())
        assertFalse(model.hasChanges)
        model.learnWord("мой", "кот")
        model.learnFix("кто", "кот")
        model.learnTouch('к', Touch(0f, 0f), large = true)
        assertEquals(
            setOf(
                key(PersonalModel.BOLDNESS, ""), key(PersonalModel.WORD, "кот"), key(PersonalModel.PAIR, "мой\tкот"),
                key(PersonalModel.FIX, "кто\tкот"), key(PersonalModel.CONFUSION, "то"), key(PersonalModel.CONFUSION, "от"),
                key(PersonalModel.LARGE_TOUCH, "к"),
            ),
            model.takeChanges().keys,
        )
        assertFalse(model.hasChanges)
    }

    @Test
    fun `forgetting a word notes every key it removed, so the save deletes them`() {
        val model = PersonalModel("ru").apply {
            learnWord("мой", "кот")
            learnFix("кто", "кот")
            learnKeptOverCorrection("кот")
            learnPhrase("мой кот")
        }
        val taken = model.takeChanges()
        model.forgetWord("Кот")
        val rows = model.rowsOf(model.takeChanges())
        assertTrue(rows.entries.none { it.tag != PersonalModel.CONFUSION && it.key.contains("кот") })
        assertTrue(
            rows.gone.containsAll(
                listOf(
                    key(PersonalModel.WORD, "кот"), key(PersonalModel.PAIR, "мой\tкот"), key(PersonalModel.FIX, "кто\tкот"),
                    key(PersonalModel.KEPT, "кот"), key(PersonalModel.PHRASE, "мой кот"),
                ),
            ),
        )
        // The change taken before the deletion reads the model as it is now: gone too.
        assertTrue(model.rowsOf(taken).gone.contains(key(PersonalModel.WORD, "кот")))
    }

    @Test
    fun `only halving changes a table as a whole`() {
        val model = PersonalModel("ru")
        repeat(20_000) { model.learnWord(null, "w$it") }
        assertTrue(model.takeChanges().tables.isEmpty())
        model.learnWord(null, "один")
        assertEquals(setOf(PersonalModel.WORD), model.takeChanges().tables)
    }

    @Test
    fun `a table noted whole drops its keys, so the notes never outgrow the tables while nothing takes them`() {
        val model = PersonalModel("ru")
        repeat(3 * 20_000) { model.learnWord(null, "w$it") } // pruned at its cap again and again, never taken
        val whole = model.takeChanges()
        assertEquals(setOf(PersonalModel.WORD), whole.tables)
        assertTrue(whole.keys.none { it.tag == PersonalModel.WORD })

        // Given back with keys of the same table taken later: the table is still written whole, alone.
        model.giveBack(PersonalModel.Changes(setOf(key(PersonalModel.WORD, "кот"), key(PersonalModel.PAIR, "мой\tкот")), emptySet()))
        model.giveBack(whole)
        val back = model.takeChanges()
        assertEquals(setOf(PersonalModel.WORD), back.tables)
        assertEquals(whole.keys + key(PersonalModel.PAIR, "мой\tкот"), back.keys)
    }

    @Test
    fun `learned-word notes that outgrow the lists turn into a whole write, also when given back`() {
        val words = LearnedWords()
        repeat(3 * LearnedWords.MAX_REMOVED) {
            words.add("w$it", WordSource.TYPED, 1L)
            words.remove("w$it", RemovedReason.DELETED, 2L) // the oldest drop off the Removed list
        }
        val c = words.takeChanges()
        assertTrue(c.whole)
        assertTrue("the notes were dropped", c.words.isEmpty() && c.removed.isEmpty())
        assertFalse(c.isEmpty)
        assertFalse(words.hasChanges)
        words.giveBack(c)
        assertTrue(words.hasChanges)
        assertTrue(words.takeChanges().whole)
    }

    @Test
    fun `a stored row the model does not keep is noted, so the save deletes it`() {
        val model = PersonalModel.fromEntries("ru", sequenceOf(PersonalModel.Entry(PersonalModel.FIX, "а\tб", doubleArrayOf(1.0))))
        assertEquals(setOf(key(PersonalModel.FIX, "а\tб")), model.rowsOf(model.takeChanges()).gone.toSet())
    }

    @Test
    fun `learned words note what changed, what moved and what dropped off the Removed list`() {
        val words = LearnedWords.parse(LearnedWords().apply { add("кот", WordSource.TYPED, 1L) }.toText())
        assertFalse(words.hasChanges)
        words.bump("кот", 2L)
        words.add("дом", WordSource.TYPED, 3L)
        var c = words.takeChanges()
        assertEquals(setOf("кот", "дом"), c.words)
        assertEquals(setOf("дом"), c.movedWords)

        words.remove("кот", RemovedReason.DELETED, 4L)
        words.add("кот", WordSource.HAND, 5L)
        c = words.takeChanges()
        assertEquals(setOf("кот"), c.movedWords)
        assertEquals(setOf("кот"), c.removed)
        val rows = words.rowsOf(c)
        assertEquals(listOf("кот"), rows.words.map { it.value.word })
        assertEquals(listOf("кот"), rows.goneRemoved)

        repeat(LearnedWords.MAX_REMOVED) {
            words.add("w$it", WordSource.TYPED, 6L)
            words.remove("w$it", RemovedReason.DELETED, 7L)
        }
        words.takeChanges()
        words.add("ещё", WordSource.TYPED, 8L)
        words.remove("ещё", RemovedReason.DELETED, 9L)
        val dropped = words.rowsOf(words.takeChanges())
        assertEquals(listOf("w0"), dropped.goneRemoved)
    }

    @Test
    fun `changes given back are kept for the next save`() {
        val words = LearnedWords()
        words.add("кот", WordSource.TYPED, 1L)
        val c = words.takeChanges()
        assertFalse(words.hasChanges)
        words.giveBack(c)
        assertEquals(setOf("кот"), words.takeChanges().movedWords)
    }
}
