package com.github.dm17ryk.smartaikeyboard.store

import com.github.dm17ryk.smartaikeyboard.engine.TabletKeys
import com.github.dm17ryk.smartaikeyboard.engine.Touch
import com.github.dm17ryk.smartaikeyboard.engine.TouchPlace
import com.github.dm17ryk.smartaikeyboard.engine.TouchTable
import com.github.dm17ryk.smartaikeyboard.ime.CorrectorRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** What is counted for My typing (#1179), how it is kept, and how it goes. */
@RunWith(RobolectricTestRunner::class)
class TypingCountsTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var dir: File
    private lateinit var counts: TypingCounts
    private val ru = TouchPlace("ru", "ru", listOf("йцукенгшщзхъ", "фывапролджэ", "ячсмитьбю"), cased = true, tablet = false, sideways = false)
    private var now = 1_000L

    @Before
    fun setUp() {
        dir = File(folder.root, "touch")
        counts = TypingCounts(dir, executor) { 20_000L }
    }

    @After
    fun tearDown() { executor.shutdownNow() }

    private fun press(ch: Char, dx: Float = 0f, dy: Float = 0f, after: Long = 250, place: TouchPlace = ru) {
        now += after
        counts.press(place, ch, Touch(dx, dy), now)
    }

    private fun delete() {
        now += 200
        counts.delete(now)
    }

    private fun read(from: TypingCounts = counts): Map<String, List<TouchTable>> {
        var all: Map<String, List<TouchTable>>? = null
        val done = CountDownLatch(1)
        from.read { all = it; done.countDown() }
        assertTrue(done.await(20, TimeUnit.SECONDS))
        return all!!
    }

    private fun table() = read().getValue("ru").single()

    private fun word(typed: String, final: String, putRight: Boolean = false) = counts.word(counts.mark(ru), typed, final, putRight)

    @Test
    fun `a key's presses, mean and spread come back from the disk`() {
        for (dx in listOf(-0.1f, 0.1f, 0.3f, 0.1f)) press('а', dx, 0.2f)
        counts.save()
        counts.await()
        val k = read(TypingCounts(dir, executor) { 20_000L }).getValue("ru").single().keys.getValue('а')
        assertEquals(4.0, k.presses, 0.0)
        assertEquals(0.1, k.meanX, 0.006)
        assertEquals(0.2, k.meanY, 0.006)
        assertEquals(0.1414, k.spreadX, 0.02)
    }

    @Test
    fun `a letter deleted at once for its neighbour was a miss, for a far key or after a pause it was not`() {
        press('п'); delete(); press('а')
        press('п'); delete(); press('я')
        press('п'); delete(); press('а', after = 2_000)
        press('п'); delete(); delete(); press('а')
        assertEquals(mapOf('а' to 1.0), table().keys.getValue('п').meant)
    }

    @Test
    fun `a correction that stayed tells the key that was meant, a lost and a doubled press, and the space bar`() {
        word("пнивет", "привет", putRight = true)
        word("привт", "привет", putRight = true)
        word("приввет", "привет")
        word("каждыйдень", "каждый день", putRight = true)
        word("пр ивет", "привет", putRight = true)
        word("привет", "привет")
        val t = table()
        assertEquals(6.0, t.words, 0.0)
        assertEquals(4.0, t.putRight, 0.0)
        assertEquals(mapOf('р' to 1.0), t.keys.getValue('н').meant)
        assertEquals(1.0, t.keys.getValue('е').lost, 0.0)
        assertEquals(1.0, t.keys.getValue('в').doubled, 0.0)
        assertEquals(1.0, t.missedSpace, 0.0)
        assertEquals(1.0, t.spaceForLetter, 0.0)
        assertEquals(0.0, t.letterForSpace, 0.0)
    }

    @Test
    fun `the time between letters goes into broad classes, a pause into none`() {
        press('а', after = 0)
        press('п', after = 90)
        press('р', after = 250)
        press('о', after = 5_000)
        counts.space(ru)
        press('л', after = 250)
        val t = table()
        assertEquals(1.0, t.speed[0], 0.0)
        assertEquals(1.0, t.speed[3], 0.0)
        assertEquals(2.0, t.speed.sum(), 0.0)
        assertEquals(1.0, t.spaces, 0.0)
    }

    @Test
    fun `letters picked with the lens are no presses`() {
        counts.press(ru, 'а', Touch(0f, 0f, picked = true), 10)
        assertTrue(read().isEmpty())
    }

    @Test
    fun `each way of holding has its own table`() {
        press('а')
        press('а', place = ru.copy(sideways = true))
        press('а', place = ru.copy(keys = TouchPlace.Keys.LARGE))
        assertEquals(3, read().getValue("ru").size)
    }

    @Test
    fun `nothing is written before the save, and the file holds no word and no time`() {
        press('п'); press('а')
        word("пнивет", "привет")
        assertFalse(dir.exists())
        counts.save()
        counts.await()
        val text = File(dir, "ru.txt").readText()
        assertFalse(text, "привет" in text || "пнивет" in text)
        assertEquals("only the day it began", "20000", text.lines().first { it.startsWith("T\t") }.substringAfterLast('\t'))
    }

    @Test
    fun `forgetting leaves nothing, and a word typed before it is not counted after`() {
        press('а')
        counts.save()
        press('а')
        val mark = counts.mark(ru)
        assertTrue(counts.forget())
        counts.word(mark, "пнивет", "привет", true)
        assertTrue(read().isEmpty())
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `a save that fails keeps the counts for the next one`() {
        dir.writeText("a file where the folder should be")
        press('а')
        counts.save()
        counts.await()
        assertTrue(dir.delete())
        assertEquals(1.0, table().presses, 0.0)
    }

    @Test
    fun `old presses fade as the whole table is halved`() {
        val t = TouchTable(ru, 1)
        repeat(20_100) { t.press("апро"[it % 4], 0.1f, 0f) }
        repeat(100) { t.missed('п', 'а') }
        t.fade()
        assertEquals(10_050.0, t.presses, 0.01)
        assertEquals(50.0, t.keys.getValue('п').meant.getValue('а'), 0.0)
        assertEquals(0.1, t.keys.getValue('п').meanX, 0.001)
    }

    @Test
    fun `a language takes at most 20 KB, the last of them go first`() {
        val tables = (1..12).map { n ->
            TouchTable(ru.copy(layout = "layout$n"), 20_000).apply {
                for (row in ru.rows) for (ch in row) {
                    repeat(40 * n) { press(ch, -0.33f, 0.27f) }
                    for (other in ru.rows.joinToString("").filter { ru.geometry.distance(ch, it)!! in 0.1..1.6 }) missed(ch, other)
                }
            }
        }
        val text = TouchTable.encode(tables)
        assertTrue("${text.toByteArray().size}", text.toByteArray().size <= 20_000)
        val kept = TouchTable.decode("ru", text).map { it.place.layout }
        assertEquals("layout1", kept.first())
        assertFalse("layout12" in kept)
        assertTrue("two ways of holding always fit: $kept", kept.size >= 2)
    }

    @Test
    fun `a broken file is read as far as it goes`() {
        assertTrue(TouchTable.decode("ru", "something else").isEmpty())
        val t = TouchTable(ru, 5).apply { press('а', 0.1f, 0f) }
        val read = TouchTable.decode("ru", TouchTable.encode(listOf(t)) + "K\tп\tNaN\t1\nM\tа\tпx\n???\n").single()
        assertEquals(setOf('а'), read.keys.keys)
        assertEquals(ru, read.place)
    }

    @Test
    fun `nothing is said of a key with under 40 presses`() {
        val t = TouchTable(ru, 1)
        repeat(39) { t.press('а', 0f, 0f) }
        assertTrue(t.misses().isEmpty())
        assertNull(t.hitShare())
        assertNull(t.lettersPerMinute())
        t.press('п', 0f, 0f)
        t.missed('п', 'а') // the 40th time а was meant
        val miss = t.misses().single()
        assertEquals('а', miss.key)
        assertEquals(1.0 / 40, miss.share, 1e-9)
        assertEquals(TouchTable.Direction.RIGHT, t.direction('а', 'п'))
        assertEquals(TouchTable.Direction.UP, t.direction('а', 'е'))
    }

    @Test
    fun `a press costs microseconds`() {
        val best = (1..20).minOf {
            val start = System.nanoTime()
            repeat(5_000) { press("привет"[it % 6], 0.1f, 0.1f) }
            (System.nanoTime() - start) / 5_000
        }
        println("TypingCounts.press: $best ns")
        assertTrue("$best ns", best < 20_000)
    }

    @Test
    fun `neighbours are told by the keys as drawn - on a tablet, and on large keys`() {
        val en = TouchPlace("en", "qwerty", listOf("qwertyuiop", "asdfghjkl", "zxcvbnm"), cased = true, tablet = false, sideways = false)
        fun meant(place: TouchPlace): Map<Char, Double> {
            counts.forget()
            press('d', place = place); delete(); press('z', place = place)
            return read().getValue("en").single().keys.getValue('d').meant
        }
        assertEquals("a phone", mapOf('z' to 1.0), meant(en))
        assertEquals("a tablet: Shift is as wide as a letter", emptyMap<Char, Double>(), meant(en.copy(tablet = true)))
        assertEquals("large keys", emptyMap<Char, Double>(), meant(en.copy(keys = TouchPlace.Keys.LARGE)))
    }

    /** The folder, its files of now read but not deleted (as when the folder is read-only). */
    private fun undeletable(stuck: () -> Boolean) = object : File(dir.path) {
        override fun listFiles(): Array<File>? = super.listFiles()?.map { f ->
            object : File(f.path) { override fun delete() = !stuck() && super.delete() } as File
        }?.toTypedArray()
    }

    @Test
    fun `numbers that cannot be deleted never come back, what is counted after them stays (#751)`() {
        var stuck = true
        fun start() = TypingCounts(undeletable { stuck }, executor) { 20_000L }
        press('а'); press('п')
        counts.save()
        counts.await()
        val first = start()
        assertFalse("not all of it could be deleted", first.forget())
        assertTrue(File(dir, "ru.txt").exists())
        assertTrue("gone for the page", read(first).isEmpty())
        assertTrue("and at the next start", read(start()).isEmpty())

        // Counts written later in its place are others: they are read.
        File(dir, "ru.txt").writeText(TouchTable.encode(listOf(TouchTable(ru, 20_000L).apply { press('о', 0f, 0f) })))
        assertEquals(setOf('о'), read(start()).getValue("ru").single().keys.keys)

        stuck = false
        assertTrue(start().forget())
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `the keys are as far apart as the corrector has them, stretched rows as usual ones`() {
        val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        val letters = rows.map { row -> row.map(Char::toString) }
        val en = TouchPlace("en", "qwerty", rows, cased = true, tablet = false, sideways = false)
        val drawn = mapOf(
            en to CorrectorRepository.Keys(letters, true),
            en.copy(keys = TouchPlace.Keys.STRETCHED) to CorrectorRepository.Keys(letters, true),
            en.copy(tablet = true) to CorrectorRepository.Keys(letters, true, tablet = TabletKeys(0.2, 0.8)),
            en.copy(keys = TouchPlace.Keys.LARGE, standardAcross = 12) to CorrectorRepository.Keys(letters, true, standardKeysAcross = 12),
        )
        for ((place, keys) in drawn) for (a in rows.joinToString("")) for (b in rows.joinToString("")) {
            assertEquals("$place $a $b", keys.geometry().distance(a, b)!!, place.geometry.distance(a, b)!!, 1e-9)
        }
    }

    @Test
    fun `in a full file the place used longest ago gives way, never the one in use`() {
        val all = ru.rows.joinToString("")
        var text = ""
        var uses = 0L
        fun kept() = TouchTable.decode("ru", text).map { it.place.layout }
        fun use(layout: String, times: Int) {
            val t = TouchTable(ru.copy(layout = layout), 20_000)
            repeat(times) { for (ch in all) t.press(ch, -0.33f, 0.27f) }
            for (a in all) for (b in all) if (ru.geometry.distance(a, b)!! in 0.1..1.6) t.missed(a, b)
            t.used = ++uses
            text = TouchTable.encode(TouchTable.merged(TouchTable.decode("ru", text), listOf(t)))
        }
        for (n in 1..12) use("layout$n", 30)
        use("new", 1)
        assertEquals(listOf("new", "layout12"), kept().take(2))
        assertFalse("the file is full: ${kept()}", "layout1" in kept())
        // The oldest one left, used again, is not the next to go.
        val oldest = kept().last()
        use(oldest, 1)
        use("newer", 1)
        assertEquals(listOf("newer", oldest), kept().take(2))
    }

    @Test
    fun `the place typed in last is told by its presses, not by a word of an earlier message`() {
        press('а')
        val before = counts.mark(ru)
        press('а', place = ru.copy(sideways = true))
        counts.word(before, "дом", "дом", false)
        assertEquals(listOf(true, false), read().getValue("ru").map { it.place.sideways })
    }

    /** A letter page without Shift, though Unicode has capitals of its letters (Georgian). */
    private val ka = TouchPlace("ka", "georgian-qwerty", listOf("ქწერტყუიოპ", "ასდფგჰჯკლ", "ზხცვბნმ"), cased = false, tablet = false, sideways = false)

    @Test
    fun `a page without Shift has its bottom row where it is drawn`() {
        fun neighbour(hit: Char, then: Char): Boolean {
            counts.forget()
            press(hit, place = ka); delete(); press(then, place = ka)
            return read().getValue("ka").single().keys.getValue(hit).meant.isNotEmpty()
        }
        for ((a, b) in listOf('ზ' to 'ა', 'ს' to 'ხ', 'დ' to 'ც', 'ფ' to 'ვ', 'გ' to 'ბ', 'ჰ' to 'ნ')) assertTrue("$a $b", neighbour(a, b))
        for ((a, b) in listOf('დ' to 'ზ', 'ჯ' to 'მ')) assertFalse("$a $b", neighbour(a, b))
    }
}
