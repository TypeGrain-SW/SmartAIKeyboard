package com.github.dm17ryk.smartaikeyboard.llm

import com.github.dm17ryk.smartaikeyboard.settings.describeDevices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmPromptTest {

    @Test
    fun `gemma 4 prompt has the system turn, the user turn and opens the model turn`() {
        val prompt = ChatFormat.GEMMA4.prompt(" Be brief. ", "Hi\n")
        assertEquals("<|turn>system\nBe brief.<turn|>\n<|turn>user\nHi<turn|>\n<|turn>model\n", prompt)
    }

    @Test
    fun `gemma 4 prompt has no thinking token, so the model answers without a reasoning pass`() {
        val prompt = StylePrompt.prompt(ChatFormat.GEMMA4, Style.GEN_Z, null, "text")
        assertFalse(prompt.contains("<|think|>"))
    }

    @Test
    fun `clean drops a thinking block and the end-of-turn mark`() {
        assertEquals("answer", ChatFormat.GEMMA4.clean("<|channel>thought\nhmm<channel|>answer<turn|>"))
        assertEquals("", ChatFormat.GEMMA4.clean("<|channel>thought\nstill thinking"))
        assertEquals("plain", ChatFormat.GEMMA4.clean("  plain \n"))
    }

    @Test
    fun `rewrite keeps the language and translate names the target`() {
        assertTrue(Style.FORMAL.task(null).contains("Keep the meaning and the language"))
        val translate = Style.LITERARY.task("Russian")
        assertTrue(translate.startsWith("Translate this text into Russian"))
        assertTrue(translate.contains("literary"))
    }

    @Test
    fun `system turn is the few-shot prompt, with rules and examples in several languages`() {
        val prompt = StylePrompt.prompt(ChatFormat.GEMMA4, Style.GEN_Z, null, "text")
        assertTrue(prompt.startsWith("<|turn>system\nYou are the rewriting engine of a phone keyboard."))
        assertTrue(StylePrompt.SYSTEM.contains("never English slang translated word by word"))
        // The worked examples have the same Task/Text shape as the real request.
        assertEquals(3, Regex("(?m)^Task: .*\\nText: .*\\nAnswer: ").findAll(StylePrompt.SYSTEM).count())
        assertTrue(StylePrompt.SYSTEM.contains("Фильм просто огонь"))
        assertTrue(StylePrompt.SYSTEM.contains("אנחנו מאחרים"))
        // The examples belong to the system turn; the user turn is only the task and the text.
        assertTrue(prompt.endsWith("<|turn>user\n${StylePrompt.user(Style.GEN_Z, null, "text")}<turn|>\n<|turn>model\n"))
    }

    @Test
    fun `fixes come first, keep the words, and become a plain translation with a target`() {
        assertEquals(listOf(Style.FIX, Style.PUNCTUATION), Style.entries.take(2))
        assertEquals(Style.FIX, Style.DEFAULT)
        assertTrue(Style.FIX.task(null).startsWith("Correct the spelling, grammar and punctuation"))
        assertTrue(Style.PUNCTUATION.task(null).contains("Keep every word as it is"))
        assertFalse(Style.FIX.task(null).startsWith("Rewrite"))
        val translate = Style.PUNCTUATION.task("Hebrew")
        assertTrue(translate.startsWith("Translate this text into Hebrew."))
        assertTrue(translate.contains("write it correctly"))
    }

    @Test
    fun `a translation names the text's language when it is known, and lets the model find it otherwise`() {
        assertEquals(
            "Translate this text from French into German. Keep the meaning and the tone, and write it correctly.",
            Style.FIX.task("German", "French"),
        )
        assertTrue(Style.FIX.task("German").startsWith("Translate this text into German."))
        assertEquals(Style.FIX.task("German"), Style.FIX.task("German", null))
        assertTrue(StylePrompt.user(Style.FIX, "German", "pain", "English").contains("from English into German"))
        // The language of the text means nothing without a target: the fixes stay as they are.
        assertEquals(Style.FIX.task(null), Style.FIX.task(null, "French"))
    }

    @Test
    fun `the main button says Translate, Fix or Rewrite`() {
        assertEquals(Style.Action.TRANSLATE, Style.FIX.action(translating = true))
        assertEquals(Style.Action.TRANSLATE, Style.GEN_Z.action(translating = true))
        assertEquals(Style.Action.FIX, Style.PUNCTUATION.action(translating = false))
        assertEquals(Style.Action.REWRITE, Style.LITERARY.action(translating = false))
    }

    @Test
    fun `user message is the task and the trimmed text, as in the bake-off`() {
        assertEquals(
            "Task: ${Style.CASUAL.task(null)}\nText: hello there",
            StylePrompt.user(Style.CASUAL, null, "  hello there \n"),
        )
    }

    @Test
    fun `stats parse the native summary line`() {
        val stats = NativeLlm.Stats.parse("41 20 120 900")!!
        assertEquals(41, stats.promptTokens)
        assertEquals(20, stats.outputTokens)
        assertEquals(120L, stats.promptMs)
        assertEquals(900L, stats.outputMs)
        assertEquals(22.2, stats.outputPerSecond, 0.1)
        assertNull(NativeLlm.Stats.parse("garbage"))
    }

    /**
     * The engine stops at min(maxTokens, context - prompt) and does not count the end-of-text token
     * (tg_engine.cpp): reaching that limit is a cut-off answer, stopping before it is a whole one (#290).
     */
    @Test
    fun `an answer that reached its token budget or the context is cut off`() {
        // A warm phone's budget of 256: reached, cut off; one short, whole.
        assertTrue(NativeLlm.Stats.parse("400 256 100 9000")!!.cutOff(maxTokens = 256, contextTokens = 2048))
        assertFalse(NativeLlm.Stats.parse("400 255 100 9000")!!.cutOff(maxTokens = 256, contextTokens = 2048))
        // The prompt left less room than the budget: the room is the limit.
        assertTrue(NativeLlm.Stats.parse("1900 148 100 9000")!!.cutOff(maxTokens = 600, contextTokens = 2048))
        assertFalse(NativeLlm.Stats.parse("1900 147 100 9000")!!.cutOff(maxTokens = 600, contextTokens = 2048))
        // Nothing written (stopped before it began): not a cut-off answer.
        assertFalse(NativeLlm.Stats.parse("0 0 0 0")!!.cutOff(maxTokens = 256, contextTokens = 2048))
    }

    @Test
    fun `devices are described as NPU, GPU and CPU`() {
        assertEquals(
            "NPU (HTP0), GPU (GPUOpenCL), CPU",
            describeDevices(listOf("CPU\tARM", "GPUOpenCL\tAdreno 840", "HTP0\tHexagon v81")),
        )
        assertEquals("CPU", describeDevices(listOf("CPU\tARM")))
    }

    @Test
    fun `the catalog model is a Q4_0 file the NPU can run, pinned to a revision`() {
        val model = LlmModel.GEMMA4_E4B
        assertTrue(model.fileName.contains("Q4_0"))
        assertTrue(model.url.contains("/resolve/bfc15c382204943c3a8fff0c750b94ae2364d7a3/"))
        assertEquals(64, model.sha256.length)
        assertEquals(model, LlmModel.byId(model.id))
    }

    @Test
    fun `a CPU with the features the libraries are built for is supported`() {
        // The Galaxy S26 Ultra's features line, trimmed.
        val core = "Features\t: fp asimd evtstrm aes atomics fphp asimdhp cpuid asimdrdm asimddp sve i8mm bf16 rng"
        assertTrue(NativeLlm.cpuSupported("processor\t: 0\n$core\n\nprocessor\t: 1\n$core\n"))
    }

    @Test
    fun `an older ARM64 CPU without i8mm is not supported, nor is one core without it`() {
        // A Cortex-A76 class core: dot product and fp16, but no i8mm or bf16.
        val old = "Features\t: fp asimd evtstrm aes atomics fphp asimdhp cpuid asimdrdm asimddp"
        val new = "Features\t: fp asimd atomics fphp asimdhp asimddp i8mm bf16"
        assertFalse(NativeLlm.cpuSupported("$old\n"))
        assertFalse(NativeLlm.cpuSupported("$new\n$old\n"))
        assertFalse(NativeLlm.cpuSupported(""))
    }
}
