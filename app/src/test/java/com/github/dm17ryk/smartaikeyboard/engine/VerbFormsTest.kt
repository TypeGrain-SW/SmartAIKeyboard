package com.github.dm17ryk.smartaikeyboard.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A verb typed with its ending cut to "т" (#805): its forms are one reading, and the word before
 * picks the form. "Он подкибыват" was kept on the phone, the margin between подкидывает and
 * подкидывал, two forms of the same verb that both fit "он".
 */
class VerbFormsTest {
    private val ru = TestData.corrector("ru", withAbbreviations = true, withNames = true)

    /** The same corrector without the "verb" and "after" lines of ru.endings: as before #805. */
    private val ruWithoutVerbs = TestData.corrector("ru", withAbbreviations = true, withNames = true, misspellings = withoutVerbLines())

    private fun withoutVerbLines(): Misspellings {
        val table = TestData.source("ru").open(LanguageEntry.MISSPELLINGS)!!.use { Misspellings.load(it) }
        val lines = TestData.source("ru").open(LanguageEntry.MISSPELLED_ENDINGS)!!.use { it.readLines() }
        val kept = lines.filterNot { it.startsWith("verb\t") || it.startsWith("after\t") }
        return table.withEndings(kept.joinToString("\n").reader().buffered())
    }

    /**
     * The learned touches of the emulator run that kept "Он подкибыват" (#805): letter, taps, the sums of
     * their offsets from the key centre. Made-up typing, no one's data.
     */
    private val touchTable = """
        а 393 87.52 110.48|б 272 72.09 56.76|в 150 -26.61 46.02|г 400 48.19 10.39|д 86 2.64 16.91|е 69 -16.23 14.11
        ж 400 107.99 93.47|з 113 14.79 15.42|и 101 -20.59 22.63|к 291 60.12 69.33|л 136 -21.96 27.91|м 199 18.47 48.43
        н 148 51.98 27.18|о 139 24.80 8.05|п 343 95.08 91.77|р 400 65.21 8.77|с 390 106.95 57.36|т 32 9.61 6.00
        у 110 28.14 5.44|ф 400 76.01 13.24|х 177 51.40 33.81|ц 400 17.45 124.09|ч 400 91.90 90.09|ш 400 70.46 70.12
        щ 400 98.62 105.47|ъ 342 70.64 29.08|ы 217 42.30 30.02|ь 36 -3.29 12.66|э 400 73.25 73.29|ю 21 7.14 2.59
        я 400 58.03 78.56
    """.trimIndent()

    private fun learnedTouches(): PersonalModel = PersonalModel.fromEntries("ru", touchTable.split('|', '\n').asSequence().map { row ->
        val (letter, n, dx, dy) = row.trim().split(' ')
        PersonalModel.Entry(PersonalModel.TOUCH, letter, doubleArrayOf(n.toDouble(), dx.toDouble(), dy.toDouble()))
    })

    /** The emulator's taps on "подкибыват": all within 0.02 of the key centres. */
    private val taps = listOf(0.01 to -0.01, 0.01 to -0.01, 0.01 to -0.01, -0.01 to 0.0, 0.01 to -0.02, 0.01 to -0.02,
        -0.01 to -0.01, -0.01 to -0.01, -0.01 to -0.01, 0.01 to -0.02).map { Touch(it.first.toFloat(), it.second.toFloat()) }

    private val issue = listOf("Надо" to "подкидывать", "Он" to "подкидывает", "Они" to "подкидывают")

    @Test
    fun `the word before picks the form, with the learned touches of the phone`() {
        ru.personal = learnedTouches()
        try {
            for ((before, form) in issue) assertEquals(before, form, ru.correct("подкибыват", before, taps).autoCorrection)
        } finally {
            ru.personal = null
        }
    }

    @Test
    fun `the word before picks the form, without learned touches`() {
        for ((before, form) in issue) {
            assertEquals(before, form, ru.correct("подкибыват", before, taps).autoCorrection)
            assertEquals(before, form, ru.correct("подкибыват", before).autoCorrection)
            assertEquals(before, form, ru.correct("подкибыват", before.lowercase()).autoCorrection)
        }
    }

    @Test
    fun `without a word that decides, nothing changes`() {
        for (before in listOf(null, BigramModel.START, "часто", "не")) {
            assertEquals("$before", ruWithoutVerbs.correct("подкибыват", before, taps), ru.correct("подкибыват", before, taps))
        }
        // #773: "убиват" is "убивать" as often as "убивает"; the strip keeps its order.
        for (typed in listOf("подкидыват", "убиват", "переоцениват")) {
            for (before in listOf(null, BigramModel.START)) {
                assertEquals("$typed after $before", ruWithoutVerbs.correct(typed, before), ru.correct(typed, before))
            }
        }
    }

    @Test
    fun `a word the usual rules put in stays their pick`() {
        // A past form with a slip: "т" lies next to "и", so "сделалт" after "они" is сделали, not сделают.
        assertEquals("сделали", ru.correct("сделалт", "они").autoCorrection)
        for ((before, typed) in listOf("они" to "сделалт", "он" to "сделалт", "она" to "зналс", "они" to "зналт", "они" to "сталт")) {
            assertEquals("$before $typed", ruWithoutVerbs.correct(typed, before), ru.correct(typed, before))
        }
    }

    @Test
    fun `another form nearly as good is left to the usual rules`() {
        // "он думат" is думал as often as думает, "он сделст" сделал or сделает (#812 review).
        val typedWords = listOf("думат", "сделст")
        for (typed in typedWords) assertEquals("он $typed", ruWithoutVerbs.correct(typed, "он"), ru.correct(typed, "он"))
        ru.personal = learnedTouches()
        ruWithoutVerbs.personal = learnedTouches()
        try {
            for (typed in typedWords) {
                assertEquals("он $typed, learned touches", ruWithoutVerbs.correct(typed, "он"), ru.correct(typed, "он"))
            }
        } finally {
            ru.personal = null
            ruWithoutVerbs.personal = null
        }
    }

    @Test
    fun `a word right as typed stays after a pronoun`() {
        for (before in listOf("он", "она", "они", "кто", "которые")) {
            for (word in listOf("автомат", "салют", "брат", "халат", "результат", "кандидат", "читает", "читают")) {
                assertNull("$before $word", ru.correct(word, before).autoCorrection)
            }
        }
        // A name the user capitalised is no verb typed short.
        assertNull(ru.correct("Подкибыват", "он", ownCapital = true).autoCorrection)
    }

    @Test
    fun `a typed word ending in another letter keeps its own reading`() {
        // "подкидывал" typed with a slip is no -ет form, whatever "он" asks for.
        val r = ru.correct("подкидвал", "он")
        assertTrue("${r.autoCorrection}", r.autoCorrection == null || r.autoCorrection == "подкидывал")
    }
}
