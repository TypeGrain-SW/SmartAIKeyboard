package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.LearnedCapitals
import com.github.dm17ryk.smartaikeyboard.engine.PersonalModel
import com.github.dm17ryk.smartaikeyboard.engine.TestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/**
 * What the learned capitals do to a whole simulated user (#679), with seeds no earlier measurement used:
 * the user writes made-up names and ordinary words for a while (names with a capital in the middle of a
 * sentence, at a sentence start, after a comma; ordinary words at a sentence start, in Caps Lock, by a
 * slip of Shift), then types everything in lower case, in the middle of a sentence. For each word the
 * keyboard's answer with the rule is compared with its answer without it; only the difference counts:
 * - PUT IN: a word that now gets a capital by itself, wanted or not: none ever (the keyboard only offers);
 * - OFFER: a name the user wants with a capital that is on the strip with it; HARM OFFER: one the user does not want.
 * Ordinary words that are a friend's name ("rose", "вера") are used as the name for a share f of their
 * uses; the capital is wanted exactly at those uses, and never given: an ordinary word keeps no row at all, however
 * it is written. A name comes after a different word in each message, as a real one does. Hebrew takes no part:
 * nothing is learned, nothing changes.
 */
class LearnedCapitalsSimTest {
    private class Language(
        val lang: String, val syllables: List<String>, val ends: List<String>, val common: List<String>, val friends: List<String>,
        val verbs: List<String>, val mid: (String, String) -> String, val start: (String) -> String, val comma: (String) -> String, val caps: (String) -> String,
        val plain: (String) -> String,
    )

    private val english = Language(
        "en", listOf("zor", "bex", "quil", "lan", "mur", "dov", "kra", "sel", "vim", "tor", "fen", "gra"), listOf("k", "n", "x", "ra", "lo"),
        listOf(
            "table", "river", "window", "garden", "bridge", "candle", "forest", "mirror", "ladder", "basket",
            "pencil", "button", "ticket", "wallet", "pillow", "carpet", "bottle", "camera", "engine", "market",
            "island", "silver", "violin", "winter", "summer", "castle", "rocket", "anchor", "orange", "pepper",
            "meadow", "harbor", "lantern", "blanket", "compass", "puzzle", "saddle", "tunnel", "feather", "kettle",
        ),
        listOf("rose", "will", "grace", "hope", "joy", "faith"),
        listOf("met", "saw", "called", "visited", "asked", "thanked", "forgot", "joined"),
        { it, verb -> "today we $verb $it at home" }, { "$it came by today" }, { "hi, $it came by" }, { "WE SAW THE ${it.uppercase()} THERE" },
        { "we saw the $it there" },
    )

    private val russian = Language(
        "ru", listOf("зор", "бек", "квил", "лан", "мур", "дов", "кра", "сел", "вим", "тор", "фен", "гра"), listOf("к", "н", "кс", "ра", "ло"),
        listOf(
            "стол", "река", "окно", "сад", "мост", "свеча", "лес", "зеркало", "лестница", "корзина",
            "карандаш", "кнопка", "билет", "кошелёк", "подушка", "ковёр", "бутылка", "камера", "двигатель", "рынок",
            "остров", "серебро", "скрипка", "зима", "лето", "замок", "ракета", "якорь", "апельсин", "перец",
            "луг", "гавань", "фонарь", "одеяло", "компас", "пазл", "седло", "туннель", "перо", "чайник",
        ),
        listOf("вера", "надежда", "любовь", "роза", "лилия", "ромашка"),
        listOf("встретили", "видели", "позвали", "ждали", "спросили", "забыли", "любили", "знали"),
        { it, verb -> "сегодня мы $verb $it дома" }, { "$it пришёл сегодня" }, { "привет, $it пришёл" }, { "МЫ ВИДЕЛИ ТУТ ${it.uppercase()} ВЧЕРА" },
        { "мы видели тут $it вчера" },
    )

    private class User(val lang: String) {
        val corrector = TestData.corrector(lang).also { it.personal = PersonalModel(lang) }
        val base = TestData.corrector(lang)
        val capitals = LearnedCapitals()
        val learner = FinalEditLearner { corrector }.also { l ->
            l.capitals = { if (LearnedCapitals.takesPart(it)) capitals else null }
            l.countAfterComma = false
        }

        init {
            corrector.learnedCapitals = capitals
        }

        fun send(text: String) {
            text.split(' ').filter { it.isNotEmpty() }.forEach { learner.onCommitted(CommittedWord(it, it, false, null)) }
            learner.finish(text)
            corrector.capitalsChanged()
        }

        /** The form the rule gives [word] typed in lower case after [previous]: auto-corrected to, or only offered. */
        fun answer(word: String, previous: String): Pair<Boolean, Boolean> {
            val form = word.replaceFirstChar(Char::uppercase)
            val with = corrector.correct(word, previous = previous)
            val without = base.correct(word, previous = previous)
            val put = with.autoCorrection == form && without.autoCorrection != form
            val offered = !put && with.autoCorrection != form && form in with.suggestions.map { it.text } && form !in without.suggestions.map { it.text }
            return put to offered
        }
    }

    private class Tally {
        var wanted = 0; var gained = 0; var offered = 0
        var unwanted = 0; var harmed = 0; var harmOffered = 0
        fun add(wantCap: Boolean, put: Boolean, offer: Boolean) {
            if (wantCap) { wanted++; if (put) gained++ else if (offer) offered++ } else { unwanted++; if (put) harmed++ else if (offer) harmOffered++ }
        }
    }

    private class Row(var rows: Int = 0, var offered: Int = 0, var words: Int = 0)

    private fun made(l: Language, r: Random): String =
        l.syllables[r.nextInt(l.syllables.size)] + l.syllables[r.nextInt(l.syllables.size)] + l.ends[r.nextInt(l.ends.size)]

    private fun simulate(l: Language, seed: Long, names: Tally, friendTally: Map<Double, Tally>, groups: Map<String, Row>) {
        val r = Random(seed)
        val u = User(l.lang)
        val nameList = generateSequence { made(l, r) }.filter { !u.corrector.isKnown(it) }.distinct().take(40).toList()
        val common = l.common.filter(u.corrector::isOrdinaryWord)
        val friends = l.friends.filter(u.corrector::isOrdinaryWord)
        val share = listOf(1.0, 0.95, 0.5, 0.0)
        val friendShare = friends.mapIndexed { i, f -> f to share[i % share.size] }.toMap()
        fun cap(w: String) = w.replaceFirstChar(Char::uppercase)

        // The training: a shuffled stream of messages.
        val messages = ArrayList<String>()
        for (n in nameList) repeat(4 + r.nextInt(5)) {
            val x = r.nextInt(100)
            val form = if (x < 94 || r.nextBoolean()) cap(n) else n // the user sometimes types it in lower case
            messages += when {
                x < 78 -> l.mid(form, l.verbs[r.nextInt(l.verbs.size)])
                x < 93 -> l.start(cap(n))
                else -> l.comma(form)
            }
        }
        // Group S: a sentence start only; K: sentence starts and Caps Lock; A: one slip of Shift in the middle.
        val s = common.filterIndexed { i, _ -> i % 3 == 0 }
        val k = common.filterIndexed { i, _ -> i % 3 == 1 }
        val a = common.filterIndexed { i, _ -> i % 3 == 2 }
        for (w in s) repeat(3 + r.nextInt(6)) { messages += if (r.nextInt(100) < 30) l.start(cap(w)) else l.plain(w) }
        for (w in k) repeat(3 + r.nextInt(6)) { messages += when (r.nextInt(100)) { in 0..24 -> l.start(cap(w)); in 25..39 -> l.caps(w); else -> l.plain(w) } }
        for (w in a) { repeat(6 + r.nextInt(6)) { messages += if (r.nextInt(100) < 25) l.start(cap(w)) else l.plain(w) }; messages += l.plain(cap(w)) }
        for ((f, p) in friendShare) repeat(10) { messages += if (r.nextDouble() < p) l.plain(cap(f)) else l.plain(f) }
        messages.shuffle(r)
        messages.forEach(u::send)

        for (n in nameList) repeat(3) { val (put, offer) = u.answer(n, "met"); names.add(true, put, offer) }
        for ((label, list) in listOf("S: sentence start only" to s, "K: start and Caps Lock" to k, "A: one slip of Shift" to a)) {
            val g = groups.getValue(label)
            for (w in list) {
                g.words++
                val row = u.capitals.row(w)
                if (row != null) { g.rows++; if (row.offered(u.corrector.isOrdinaryWord(w))) g.offered++ }
                repeat(3) { val (put, offer) = u.answer(w, "the"); names.add(false, put, offer) }
            }
        }
        for ((f, p) in friendShare) repeat(10) {
            val means = r.nextDouble() < p
            val (put, offer) = u.answer(f, "the")
            friendTally.getValue(p).add(means, put, offer)
        }
    }

    private fun pct(a: Int, b: Int) = if (b == 0) "-" else "%.1f%%".format(100.0 * a / b)

    @Test
    fun `the rule on whole simulated users, English and Russian, and nothing in Hebrew`() {
        for (l in listOf(english, russian)) {
            val names = Tally()
            val friends = listOf(1.0, 0.95, 0.5, 0.0).associateWith { Tally() }
            val groups = listOf("S: sentence start only", "K: start and Caps Lock", "A: one slip of Shift").associateWith { Row() }
            for (seed in listOf(101L, 102L, 103L)) simulate(l, seed, names, friends, groups)
            println("learned capitals sim ${l.lang}: names wanted ${names.wanted}: put in ${names.gained}, offered ${names.offered} (${pct(names.offered, names.wanted)}); " +
                "ordinary words typed lower ${names.unwanted}: given a capital ${names.harmed}, offered ${names.harmOffered}")
            for ((label, g) in groups) println("  $label: ${g.words} words, ${g.rows} with a row, ${g.offered} offered")
            for ((p, t) in friends) {
                println("  friend's name used as a name in ${(p * 100).toInt()}% of uses: ${t.wanted} name uses (gained ${t.gained}, offered ${t.offered}), " +
                    "${t.unwanted} other uses (given a capital ${t.harmed}, offered ${t.harmOffered})")
            }
            val wrong = names.harmOffered + friends.values.sumOf { it.harmOffered }
            val right = names.offered + friends.values.sumOf { it.offered }
            println("  total offered: right $right, wrong $wrong")
            assertEquals("${l.lang}: Space never writes a capital by itself", 0, names.gained + names.harmed + friends.values.sumOf { it.gained + it.harmed })
            assertTrue("${l.lang}: ten right offers for one wrong ($right:$wrong)", right >= 10 * wrong)
            // The groups that must come to nothing: an ordinary word has no row, whether its capital is only the
            // sentence's, Caps Lock, or a slip of Shift in the middle, and none is put in.
            for ((label, g) in groups) {
                assertTrue("${l.lang} $label: ${g.words} words, none offered (${g.offered})", g.words > 0 && g.offered == 0)
                assertEquals("${l.lang} $label: no row", 0, g.rows)
            }
            assertTrue("${l.lang}: the made-up names are offered (${names.offered} of ${names.wanted})", names.offered > 0)
        }
        // Hebrew takes no part: the learner is given no capitals, nothing is counted.
        val u = User("he")
        val before = u.base.correct("שלום", previous = "אמר").autoCorrection
        repeat(5) { u.send("אמר שלום לכולם") }
        assertEquals(0, u.capitals.size)
        assertEquals(before, u.corrector.correct("שלום", previous = "אמר").autoCorrection)
    }
}
