package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.llm.Style
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StylePanelLogicTest {

    /** A report (#676) names the tool, and never an own instruction's words. */
    @Test
    fun reportNames() {
        assertEquals("Fix & style (Pirate)", StylePanelLogic.reportName(Style.PIRATE, null))
        assertEquals("Fix & style (Pirate, in German)", StylePanelLogic.reportName(Style.PIRATE, "German"))
        assertEquals("Fix & style (Your own)", StylePanelLogic.reportName(null, null))
    }
    @Test
    fun `same language comes first, then the keyboard's languages, each language once`() {
        val targets = StylePanelLogic.targets(listOf("Ru", "He", "En"))
        assertEquals(StylePanelLogic.SAME_LANGUAGE, targets[0])
        assertEquals(listOf("Russian", "Hebrew", "English"), targets.subList(1, 4).map { it.language })
        val languages = targets.drop(1).map { it.language }
        assertEquals(languages.distinct(), languages)
        assertEquals(1 + (StylePanelLogic.COMMON + StylePanelLogic.MORE).distinct().size, targets.size)
    }

    @Test
    fun `the most used languages come before the rest, the rest by English name`() {
        val targets = StylePanelLogic.targets(emptyList()).drop(1)
        assertEquals(StylePanelLogic.COMMON, targets.take(StylePanelLogic.COMMON.size).map { it.code })
        val rest = targets.drop(StylePanelLogic.COMMON.size).map { it.language!! }
        assertEquals(rest.sortedBy { it.lowercase() }, rest.map { it })
    }

    @Test
    fun `the search keeps every language for a blank query and filters by name or code`() {
        val targets = StylePanelLogic.targets(listOf("ru", "en"))
        assertEquals(targets, StylePanelLogic.searchTargets(targets, "  "))
        assertEquals("ru", StylePanelLogic.searchTargets(targets, "русс").first().code)
        assertEquals("he", StylePanelLogic.searchTargets(targets, "hebrew").first().code)
        assertEquals("de", StylePanelLogic.searchTargets(targets, "de").first().code)
        // Same language is not a language: a query leaves it out.
        assertTrue(StylePanelLogic.searchTargets(targets, "same").none { it.code == null })
        assertEquals(emptyList<StylePanelLogic.Target>(), StylePanelLogic.searchTargets(targets, "xyzzy"))
    }

    @Test
    fun `chips name each language in that language, prompts in English`() {
        val russian = StylePanelLogic.targets(listOf("ru"))[1]
        assertEquals("Русский", russian.label)
        assertEquals("Russian", russian.language)
    }

    @Test
    fun `the answer budget grows with the text and stays within the context`() {
        val short = StylePanelLogic.maxTokens("Hi")
        val long = StylePanelLogic.maxTokens("x".repeat(RewriteEdit.MAX_CHARS))
        assertTrue(short in 64..128)
        assertTrue(long > short)
        assertTrue(long <= 1024)
    }

    @Test
    fun `the engine is named the way people know it`() {
        assertEquals("NPU", StylePanelLogic.engineName("HTP0"))
        assertEquals("GPU", StylePanelLogic.engineName("GPUOpenCL"))
        assertEquals("CPU", StylePanelLogic.engineName("CPU"))
        assertEquals("", StylePanelLogic.engineName(""))
    }
}
