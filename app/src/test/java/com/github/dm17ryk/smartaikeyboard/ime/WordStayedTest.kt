package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import com.github.dm17ryk.smartaikeyboard.engine.TouchPlace
import com.github.dm17ryk.smartaikeyboard.store.TypingCounts
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File
import java.util.concurrent.Executors

/** Which words the learner tells the counts of My typing (#1179): those that stayed, each once. */
class WordStayedTest {
    private val ru: Corrector = TestData.corrector("ru").also { it.personal = PersonalModel("ru") }
    private val place = TouchPlace("ru", "ru", listOf("йцукенгшщзхъ", "фывапролджэ", "ячсмитьбю"), tablet = false, sideways = false)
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
}