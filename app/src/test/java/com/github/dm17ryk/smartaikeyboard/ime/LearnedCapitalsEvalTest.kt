package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The learned capitals of simulated users (#679), English and Russian, none of whom typed anything before:
 * - 200 made-up names, each in three messages with a capital, after a different word each time: all offered;
 * - 40 ordinary words written in lower case and with a capital by accident twice (and once after a comma): none offered,
 *   whatever the order of the two;
 * - ordinary words that are a friend's name ("Rose", "Вера"), written with a capital five times: no row, none offered
 *   (an ordinary word never gets a capital of its own, #807).
 * The same with a capital after a comma ("Hi, Anna") counted, which is off: the printed line says what switching it on would cost.
 */
class LearnedCapitalsEvalTest {
    private class Language(
        val lang: String,
        val syllables: List<String>,
        val common: List<String>,
        val friends: List<String>,
        val sentence: (String) -> String,
        val greeting: (String) -> String,
        val lowerSentence: (String) -> String,
        val met: String,
        val verbs: List<String>,
    )

    private val english = Language(
        "en", listOf("zor", "bex", "quil", "lan", "mur", "dov", "kra", "sel", "vim", "tor"),
        listOf(
            "table", "river", "window", "garden", "bridge", "candle", "forest", "mirror", "ladder", "basket",
            "pencil", "button", "ticket", "wallet", "pillow", "carpet", "bottle", "camera", "engine", "market",
            "island", "silver", "violin", "winter", "summer", "castle", "rocket", "anchor", "orange", "pepper",
            "meadow", "harbor", "lantern", "blanket", "compass", "puzzle", "saddle", "tunnel", "feather", "kettle",
        ),
        listOf("rose", "will", "grace", "hope", "joy", "faith"),
        { "today we met $it at home" }, { "hi, $it came by" }, { "we saw the $it there" },
        "met", listOf("met", "saw", "called"),
    )

    private val russian = Language(
        "ru", listOf("зор", "бек", "квил", "лан", "мур", "дов", "кра", "сел", "вим", "тор"),
        listOf(
            "стол", "река", "окно", "сад", "мост", "свеча", "лес", "зеркало", "лестница", "корзина",
            "карандаш", "кнопка", "билет", "кошелёк", "подушка", "ковёр", "бутылка", "камера", "двигатель", "рынок",
            "остров", "серебро", "скрипка", "зима", "лето", "замок", "ракета", "якорь", "апельсин", "перец",
            "луг", "гавань", "фонарь", "одеяло", "компас", "пазл", "седло", "туннель", "перо", "чайник",
        ),
        listOf("вера", "надежда", "любовь", "роза", "лилия", "ромашка"),
        { "сегодня мы встретили $it дома" }, { "привет, $it пришёл" }, { "мы видели тут $it вчера" },
        "встретили", listOf("встретили", "видели", "позвали"),
    )

    private class User(lang: String, afterComma: Boolean) {
        val corrector = TestData.corrector(lang).also { it.personal = PersonalModel(lang) }
        val capitals = LearnedCapitals()
        val learner = FinalEditLearner { corrector }.also { l ->
            l.capitals = { capitals }
            l.countAfterComma = afterComma
        }

        fun send(text: String) {
            text.split(' ').filter { it.isNotEmpty() }.forEach { learner.onCommitted(CommittedWord(it, it, false, null)) }
            learner.finish(text)
        }

        fun offered(word: String): Boolean = capitals.offeredFor(word, corrector.isOrdinaryWord(word)) != null
    }

    private data class Outcome(val names: Int, val ordinary: Int, val ordinaryRows: Int, val friends: Int, val friendCount: Int)

    private fun simulate(l: Language, afterComma: Boolean): Outcome {
        val u = User(l.lang, afterComma)
        val names = List(200) { i -> l.syllables[i % 10] + l.syllables[(i / 10) % 10] + l.syllables[(i / 100 + 3) % 10] + "к" }
        val common = l.common.filter(u.corrector::isOrdinaryWord)
        val friends = l.friends.filter(u.corrector::isOrdinaryWord)
        assertTrue("the ${l.lang} dictionary has most of the ordinary words: ${common.size}", common.size >= 30)
        assertTrue("and some of the friends' names: ${friends.size}", friends.size >= 3)
        for (n in names) {
            val name = n.replaceFirstChar(Char::uppercase)
            for (verb in l.verbs) u.send(l.sentence(name).replace(l.met, verb))
        }
        // Ordinary words: the first half typed in lower case first, the second half with the accidents first.
        for ((i, w) in common.withIndex()) {
            val cap = w.replaceFirstChar(Char::uppercase)
            if (i % 2 == 0) repeat(5) { u.send(l.lowerSentence(w)) }
            u.send(l.lowerSentence(cap))
            u.send(l.greeting(cap))
            if (i % 2 == 1) repeat(20) { u.send(l.lowerSentence(w)) }
        }
        for (f in friends) repeat(5) { u.send(l.lowerSentence(f.replaceFirstChar(Char::uppercase))) }
        return Outcome(
            names.count(u::offered), common.count(u::offered), common.count { u.capitals.row(it) != null } + friends.count { u.capitals.row(it) != null },
            friends.count(u::offered), friends.size,
        )
    }

    @Test
    fun `names are offered after three messages, ordinary words never, in English and Russian`() {
        for (l in listOf(english, russian)) {
            val off = simulate(l, afterComma = false)
            val on = simulate(l, afterComma = true)
            println("learned capitals eval ${l.lang}: made-up names put in ${off.names}/200 (comma on: ${on.names}/200); ordinary words put in " +
                "${off.ordinary} (comma on: ${on.ordinary}), with a row ${off.ordinaryRows} (comma on: ${on.ordinaryRows}); " +
                "friends' names put in ${off.friends}/${off.friendCount} (comma on: ${on.friends}/${on.friendCount})")
            assertEquals(l.lang, 200, off.names)
            assertEquals(l.lang, 200, on.names)
            assertEquals("${l.lang}: an ordinary word with two accidents is no name", 0, off.ordinary)
            assertEquals(l.lang, 0, on.ordinary)
            assertEquals("${l.lang}: a friend's name written five times is no name", 0, off.friends)
            assertEquals(l.lang, 0, on.friends)
            assertEquals("${l.lang}: an ordinary word keeps no row", 0, off.ordinaryRows)
            assertEquals(l.lang, 0, on.ordinaryRows)
        }
    }
}
