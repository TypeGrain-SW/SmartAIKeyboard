package com.github.dm17ryk.smartaikeyboard.llm.catalog

import com.github.dm17ryk.smartaikeyboard.llm.ModelImport
import com.github.dm17ryk.smartaikeyboard.llm.ModelProblem
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogFixtures.BILLION
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogFixtures.GB
import com.github.dm17ryk.smartaikeyboard.llm.catalog.CatalogFixtures.model
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "For this phone" and the greyed models (#327): what fits by memory and free room. */
class PhonePicksTest {
    private val a = model("x/a", downloads = 100, parameters = BILLION)
    private val b = model("x/b", downloads = 500, parameters = 2 * BILLION)
    private val c = model("x/c", downloads = 300, parameters = 5 * BILLION)
    private val d = model("x/d", downloads = 50, parameters = 6 * BILLION)
    private val e = model("x/e", downloads = 10, parameters = 9 * BILLION)
    private val tooBig = model("x/f", downloads = 99_999, parameters = 12 * BILLION)
    private val gated = model("x/gated", downloads = 9_999, parameters = BILLION, gated = true)
    private val base = model("x/base", downloads = 9_999, parameters = BILLION, template = false)
    private val unknown = model("x/unknown", downloads = 9_999, parameters = 0)
    private val all = listOf(a, b, c, d, e, tooBig, gated, base, unknown)

    /** 8 GB of memory and 20 GB free: room for 6 GB, so Fast up to 2 GB, Balanced up to 4, Best up to 6. */
    private val phone = ModelImport.Phone(freeBytes = 20 * GB, totalRamBytes = 8 * GB)

    @Test
    fun `each tier takes the most downloaded model of its share of the room`() {
        val picks = PhonePicks.picks(all, phone)
        assertEquals(listOf(Pick.Tier.FAST to b, Pick.Tier.BALANCED to c, Pick.Tier.BEST to e), picks.map { it.tier to it.model })
        assertTrue(picks.all { it.quant == "Q4_K_M" })
        assertEquals(ModelFit.estimate(c, "Q4_K_M"), picks[1].sizeBytes)
    }

    @Test
    fun `gated, base, unknown-size and too-big models are never picked`() {
        val picked = PhonePicks.picks(all, phone).map { it.model }
        listOf(tooBig, gated, base, unknown).forEach { assertTrue(it.repo, it !in picked) }
    }

    @Test
    fun `the Quant filter changes the sizes and so the picks`() {
        val picks = PhonePicks.picks(all, phone, quant = "Q8_0")
        assertEquals(listOf(Pick.Tier.FAST to b, Pick.Tier.BEST to c), picks.map { it.tier to it.model })
        assertTrue(picks.all { it.quant == "Q8_0" })
    }

    @Test
    fun `the filters narrow the picks like the list`() {
        val filtered = CatalogQuery.apply(all, "", CatalogFilters(size = SizeBand.LARGE), SortBy.DOWNLOADS)
        assertEquals(listOf(e), PhonePicks.picks(filtered, phone).map { it.model })
    }

    @Test
    fun `a small phone gets smaller picks, and a full one none`() {
        val small = ModelImport.Phone(freeBytes = 100 * GB, totalRamBytes = 2 * GB)
        assertEquals(listOf(Pick.Tier.BALANCED to a, Pick.Tier.BEST to b), PhonePicks.picks(all, small).map { it.tier to it.model })
        assertEquals(emptyList<Pick>(), PhonePicks.picks(all, ModelImport.Phone(freeBytes = GB / 2, totalRamBytes = 8 * GB)))
    }

    @Test
    fun `the room is the smaller of the memory share and the free storage less 1 GB`() {
        assertEquals(6 * GB, PhonePicks.room(phone))
        assertEquals(3 * GB, PhonePicks.room(ModelImport.Phone(freeBytes = 4 * GB, totalRamBytes = 8 * GB)))
        assertEquals(9 * GB, PhonePicks.room(ModelImport.Phone(freeBytes = 10 * GB, totalRamBytes = 0)))
    }

    @Test
    fun `a model that would not fit is greyed with the reason`() {
        assertEquals(ModelProblem.NotChat, ModelFit.problem(base, "Q4_K_M", phone))
        assertTrue(ModelFit.problem(tooBig, "Q4_K_M", phone) is ModelProblem.TooBig)
        val full = ModelImport.Phone(freeBytes = 2 * GB, totalRamBytes = 16 * GB)
        assertTrue(ModelFit.problem(c, "Q4_K_M", full) is ModelProblem.NoSpace)
        assertNull(ModelFit.problem(a, "Q4_K_M", phone))
        assertNull(ModelFit.problem(unknown, "Q4_K_M", phone))
    }

    @Test
    fun `the quantisation shown is the one asked for, else a phone-friendly one, else the first`() {
        assertEquals("Q8_0", ModelFit.quantFor(a, "Q8_0"))
        assertEquals("Q4_K_M", ModelFit.quantFor(a, "Q6_K"))
        assertEquals("Q4_0", ModelFit.quantFor(model("x/y", quants = listOf("Q8_0", "Q4_0"))))
        assertEquals("F16", ModelFit.quantFor(model("x/z", quants = listOf("F16"))))
        assertNull(ModelFit.quantFor(model("x/n", quants = emptyList())))
    }

    @Test
    fun `sizes are estimated from the parameters and the bits of the quantisation`() {
        assertEquals(1_062_500_000L, ModelFit.estimate(BILLION, "Q8_0"))
        assertEquals(611_250_000L, ModelFit.estimate(BILLION, "Q4_K_M"))
        assertEquals(0L, ModelFit.estimate(0, "Q4_K_M"))
    }
}
