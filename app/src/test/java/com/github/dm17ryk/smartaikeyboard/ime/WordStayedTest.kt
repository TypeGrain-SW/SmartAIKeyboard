package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.TouchPlace
import com.github.dm17ryk.smartaikeyboard.store.TypingCounts
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.concurrent.Executors

/** Which words the learner tells the counts of My typing (#1179): those that stayed, each once. */
class WordStayedTest {
    private val ru: Corrector = TestData.corrector("ru").also { it.personal = PersonalModel("ru") }
    private val place = TouchPlace("ru", "ru", listOf("йцукенгшщзхъ", "фывапролджэ", "ячсмитьбю"), cased = true, tablet = false, sideways = false)
    private val counts = TypingCounts(File("unused"), Executors.newSingleThreadExecutor { Thread(it).apply { isDaemon = true } }) { 1L }
    private val told = ArrayList<Triple<String, String, Boolean>>()
    private var counting = true
    private val learner = FinalEditLearner { ru }.apply {
        countsIn = { if (counting) counts.mark(place) else null }
        onWordStayed = { _, typed, final, putRight -> told += Triple(typed, final, putRight) }
    }

    private fun commit(typed: String, committed: String = typed, corrected: Boolean = false, picked: Boolean = false, address: Boolean = false) =
        learner.onCommitted(CommittedWord(typed, committed, corrected, touches = null, picked = picked, address = address))

    @Test
    fun `a correction that stayed is told, one put back is told as typed`() {
        commit("пнивет", "привет", corrected = true)
        learner.finish("привет")
        commit("дома", "дом", corrected = true)
        learner.finish("дома")
        assertEquals(listOf(Triple("пнивет", "привет", true), Triple("дома", "дома", false)), told)
    }

    @Test
    fun `two words made of one are told once, and only when both stayed`() {
        commit("каждыйдень", "каждый день", corrected = true)
        learner.finish("каждый день")
        commit("каждыйдень", "каждый день", corrected = true)
        learner.finish("каждый")
        assertEquals(listOf(Triple("каждыйдень", "каждый день", true)), told)
    }

    @Test
    fun `a typo mended by hand is told, a word rewritten is not`() {
        commit("тв")
        learner.finish("ты")
        commit("собака")
        learner.finish("кошка")
        assertEquals(listOf(Triple("тв", "ты", false)), told)
    }

    @Test
    fun `a word completed from the strip is no slip, and an address and a field not counted tell nothing`() {
        commit("толь", "только", picked = true)
        learner.finish("только")
        commit("дом", address = true)
        learner.finish("дом")
        counting = false
        commit("дом")
        learner.finish("дом")
        assertEquals(listOf(Triple("толь", "толь", false)), told)
    }

    /** A learner whose dictionary is still loading, and where each word it tells of was typed. */
    private inner class Loading {
        var dictionary: Corrector? = null
        var here: TouchPlace? = place
        val where = ArrayList<Pair<String, String>>()
        val learner = FinalEditLearner { dictionary }.apply {
            language = { "ru" }
            loading = { dictionary == null }
            countsIn = { here?.let(counts::mark) }
            onWordStayed = { mark, typed, _, _ -> if (mark.generation == counts.mark(place).generation) where += mark.place.lang to typed }
        }

        fun type(word: String) = learner.onCommitted(CommittedWord(word, word, corrected = false, touches = null))
        fun loaded() { dictionary = ru; learner.onLoaded("ru", ru) }
    }

    private val english = TouchPlace("en", "en", listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), cased = true, tablet = false, sideways = false)

    @Test
    fun `a word that waited for its dictionary is told where it was typed, not where the keys are by then`() {
        for (sentFirst in listOf(true, false)) {
            val l = Loading()
            l.type("привет")
            if (sentFirst) l.learner.finish("привет")
            l.here = english
            l.loaded()
            if (!sentFirst) l.learner.finish("привет")
            assertEquals("sent first: $sentFirst", listOf("ru" to "привет"), l.where)
        }
    }

    @Test
    fun `a word that waited counts by the field it was typed in, not by the one open as its dictionary comes`() {
        val ordinary = Loading()
        ordinary.type("привет")
        ordinary.learner.finish("привет")
        ordinary.here = null // a password field now
        ordinary.loaded()
        assertEquals(listOf("ru" to "привет"), ordinary.where)

        val dictated = Loading()
        dictated.here = null
        dictated.type("привет")
        dictated.learner.finish("привет")
        dictated.here = place
        dictated.loaded()
        assertEquals(emptyList<Any>(), dictated.where)
    }

    @Test
    fun `a word that waited while the numbers were deleted is not counted after`() {
        val l = Loading()
        l.type("привет")
        l.learner.finish("привет")
        counts.forget()
        l.loaded()
        assertEquals(emptyList<Any>(), l.where)
    }

    @Test
    fun `a word put back or picked for later stays where it was typed`() {
        val l = Loading().apply { loaded() }
        l.learner.onCommitted(CommittedWord("дома", "дом", corrected = true, touches = null))
        l.here = english
        l.learner.onUndone("дома", null, 0)
        l.learner.finish("дома")
        l.here = place
        l.type("толь")
        l.here = english
        l.learner.onReplaced(CommittedWord("толь", "только", corrected = false, touches = null, picked = true), "", true, null)
        l.learner.finish("только")
        assertEquals(listOf("ru" to "дома", "ru" to "толь"), l.where)
    }

    @Test
    fun `a word deleted and typed again is one word`() {
        commit("превет")
        commit("привет")
        learner.finish("привет")
        assertEquals(listOf(Triple("привет", "привет", false)), told)
    }

    @Test
    fun `a pick over a corrected word blames no key, over a word as typed the one pressed`() {
        fun pick(over: String, word: String) =
            learner.onReplaced(CommittedWord(over, word, corrected = false, touches = null, picked = true), "", true, null)
        commit("дпм", "дом", corrected = true)
        pick("дом", "дым")
        learner.finish("дым")
        assertEquals("о was never pressed", emptyList<Any>(), told)
        commit("дпм")
        pick("дпм", "дом")
        learner.finish("дом")
        assertEquals(listOf(Triple("дпм", "дом", false)), told)
    }

    @Test
    fun `a word put back that was not typed so blames no key`() {
        // The undo of a later change puts a correction back, not what was typed.
        commit("дпм", "дом", corrected = true)
        learner.onUndone("дом", null, 0)
        learner.finish("дым")
        assertEquals(emptyList<Any>(), told)
    }

    @Test
    fun `a word of two parts with one part mended by hand is not told as that part`() {
        commit("кто-тл")
        learner.finish("кто-то")
        assertEquals(emptyList<Any>(), told)
    }

    @Test
    fun `a letter picked with the lens is blamed for nothing`() {
        val hit = Touch(0f, 0f)
        learner.onCommitted(CommittedWord("дпм", "дом", corrected = true, touches = listOf(hit, Touch(0f, 0f, picked = true), hit)))
        learner.finish("дом")
        assertEquals(listOf(Triple("дпм", "дпм", true)), told)
    }
}
