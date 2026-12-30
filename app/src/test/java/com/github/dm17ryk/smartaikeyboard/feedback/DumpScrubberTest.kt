package com.github.dm17ryk.smartaikeyboard.feedback

import com.github.dm17ryk.smartaikeyboard.ime.PickedFirstOrder
import com.github.dm17ryk.smartaikeyboard.ui.EntranceAnimator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DumpScrubberTest {
    /** Words typed, shown or pasted: none may be left anywhere in a scrubbed dump. */
    private val words = listOf(
        "Zebrafis", "Zebrafish", "Привет", "שלום", "mysecret", "Quokka", "pastaword", "Margarita",
        "com.whatsapp", "🦘",
    )

    /** Events as DebugLog writes them, holding [words] in every field that can carry text. */
    private val events = listOf(
        """{"t":1000,"e":"key","k":"Z","mode":"ALPHA","dx":0.12,"dy":-0.3,"hold":85}""",
        """{"t":1001,"e":"key","k":"SPACE","mode":"ALPHA"}""",
        """{"t":1002,"e":"key","k":"7","mode":"NUM"}""",
        """{"t":1003,"e":"key","k":"?","mode":"ALPHA"}""",
        """{"t":1004,"e":"key","k":"DELETE_WORD","mode":"ALPHA"}""",
        """{"t":1005,"e":"key","k":"LANG","mode":"ALPHA"}""",
        """{"t":1006,"e":"word","typed":"Zebrafis","unmixed":"Zebrafish","context":["Привет"],"committed":"Zebrafish",""" +
            """"corrected":true,"why":"margin","checked":true,"known":false,"typedScore":-3.25,""" +
            """"candidates":[["Zebrafish","WORD",-1.5,2]],"ms":12,"lang":"en"}""",
        """{"t":1007,"e":"suggest","word":"Quokka","shown":["Quokka","mysecret"],"auto":"Quokka",""" +
            """"phrase":"pastaword","fragment":false,"lang":"ru"}""",
        """{"t":1008,"e":"text","why":"finish","app":"com.whatsapp","text":"שלום mysecret\nMargarita"}""",
        """{"t":1009,"e":"learn_revert","typed":"Margarita","corrected":"Margaritas","lang":"he"}""",
        """{"t":1010,"e":"learn_fix","typed":"Zebrafis","committed":"Zebrafish","final":"Margarita","corrected":true,"forgotten":false,"lang":"en"}""",
        """{"t":1011,"e":"undo_kept","restored":"pastaword","learned":"pastaword","lang":"en"}""",
        """{"t":1012,"e":"field","app":"com.whatsapp","inputType":131073,"imeOptions":1073741830,"restarting":false}""",
        """{"t":1013,"e":"emoji","typed":"Quokka","emoji":"🦘","lang":"en"}""",
        """{"t":1014,"e":"slow_key","k":"Q","ms":240}""",
        """{"t":1015,"e":"keys_back","shown":"TOOLS","panelOpen":true,"typing":false}""",
        """{"t":1016,"e":"new_event","word":"Zebrafish","count":3}""",
        """{"t":1017,"e":"llm_run","style":"FORMAL","translate":false,"chars":42,"thermal":"none","threads":4,"maxTokens":256}""",
    )

    /** The app's log, with words in error messages and in other code's lines. */
    private val log = listOf(
        "--------- beginning of main",
        "12-11 10:15:30.123  1234  1234 W ClipStore: clipboard history not read; trying again next time",
        "12-11 10:15:30.123  1234  1234 W ClipStore: org.json.JSONException: Unterminated string at character 12 of [{\"text\":\"mysecret",
        "12-11 10:15:30.123  1234  1234 W ClipStore: Margarita.Quokka: \"}]",
        "12-11 10:15:30.123  1234  1234 W ClipStore: \tat org.json.JSONTokener.syntaxError(JSONTokener.java:452)",
        "12-11 10:15:30.123  1234  1234 W ClipStore: \tat com.github.dm17ryk.smartaikeyboard.ime.ClipStore.read(ClipStore.kt:40)",
        "12-11 10:15:30.123  1234  1234 W ClipStore: Caused by: java.lang.IllegalStateException: Привет",
        "12-11 10:15:30.123  1234  1234 W ClipStore: \t... 12 more",
        "12-11 10:15:31.000  1234  1240 I chromium: [INFO:CONSOLE] \"Quokka\"",
        "12-11 10:15:31.001  1234  1234 D InputMethodManager: showSoftInput Zebrafish",
        "12-11 10:15:31.002  1234  1251 I TypegrainLlm: Loaded model.gguf on GPU with 4 threads in 812 ms",
    )

    private val state = listOf("process" to "keyboard", "debug mode" to "on", "incognito" to "off")

    private fun assertNoWords(text: String) {
        words.forEach { assertFalse("\"$it\" is left in:\n$text", text.contains(it)) }
    }

    @Test
    fun `a dump of events and log lines with words holds none of them, and keeps the numbers`() {
        val dump = CrashDump.format(state, DumpScrubber.events(events), DumpScrubber.log(log))
        val info = CrashInfo(CrashKind.JAVA, 1L, "1.0", "Google Pixel 8, Android 15 (API 35)", "keyboard", "X", "trace", dump)
        val sent = RelayPayload.json(info, null)!!

        listOf(dump, sent, CrashReport.text(info), CrashReport.serialize(info)).forEach(::assertNoWords)
        listOf("\"dx\":0.12", "\"dy\":-0.3", "\"hold\":85", "\"typedScore\":-3.25", "\"ms\":12", "\"inputType\":131073",
            "\"ms\":240", "\"chars\":42", "\"threads\":4", "\"maxTokens\":256", "\"t\":1017").forEach {
            assertTrue("$it is kept", dump.contains(it))
        }
    }

    @Test
    fun `each event keeps only the fields its allowlist names`() {
        val out = DumpScrubber.events(events)
        assertEquals("""{"t":1000,"e":"key","k":"letter","mode":"ALPHA","dx":0.12,"dy":-0.3,"hold":85}""", out[0])
        assertEquals(
            """{"t":1006,"e":"word","corrected":true,"why":"margin","checked":true,"known":false,"typedScore":-3.25,"candidates":1,"ms":12,"lang":"en"}""",
            out[6],
        )
        assertEquals("""{"t":1007,"e":"suggest","fragment":false,"lang":"ru"}""", out[7])
        assertEquals("""{"t":1008,"e":"text","why":"finish"}""", out[8])
        assertEquals("""{"t":1009,"e":"learn_revert","lang":"he"}""", out[9])
        assertEquals("""{"t":1010,"e":"learn_fix","corrected":true,"forgotten":false,"lang":"en"}""", out[10])
        assertEquals("""{"t":1012,"e":"field","inputType":131073,"imeOptions":1073741830,"restarting":false}""", out[12])
        assertEquals("""{"t":1015,"e":"keys_back","shown":"TOOLS","panelOpen":true,"typing":false}""", out[15])
    }

    /** #328: an own instruction is kept as its length, never its words, even if a field held them. */
    @Test
    fun `an own instruction keeps only its length`() {
        assertEquals(
            """{"t":7,"e":"style_own","chars":15,"recent":true,"translate":false}""",
            DumpScrubber.event("""{"t":7,"e":"style_own","chars":15,"recent":true,"translate":false,"instruction":"make it shorter"}"""),
        )
    }

    @Test
    fun `a slow key keeps its steps and the phone's state (#292)`() {
        val line = """{"t":7,"e":"slow_key","k":"Q","ms":97,"wait":4,"ic_read":81,"commit":2,"session":0,"suggest":5,"draw":3,""" +
            """"log":1,"rest":4,"ic_reads":3,"ic_writes":4,"ic_max":40,"thermal":"moderate","powerSave":false,""" +
            """"importance":125,"foreground":true,"app":"com.whatsapp"}"""
        assertEquals(
            """{"t":7,"e":"slow_key","k":"letter","ms":97,"wait":4,"ic_read":81,"commit":2,"session":0,"suggest":5,"draw":3,""" +
                """"log":1,"rest":4,"ic_reads":3,"ic_writes":4,"ic_max":40,"thermal":"moderate","powerSave":false,""" +
                """"importance":125,"foreground":true}""",
            DumpScrubber.event(line),
        )
    }

    /** #331: an entrance ended by its safety net keeps what may have held it up, numbers and switches only. */
    @Test
    fun `an entrance stall keeps the animator's and the window's state`() {
        val line = """{"t":9,"e":"entrance_stall","phase":"noEnd","keys":49,"started":true,"running":true,""" +
            """"attached":true,"shown":true,"windowVisible":true,"scale":1.0,"firstFrameMs":1180,"frames":31,"lateMs":0,""" +
            """"app":"com.whatsapp","text":"Zebrafish"}"""
        assertEquals(
            """{"t":9,"e":"entrance_stall","phase":"noEnd","keys":49,"started":true,"running":true,""" +
                """"attached":true,"shown":true,"windowVisible":true,"scale":1.0,"firstFrameMs":1180,"frames":31,"lateMs":0}""",
            DumpScrubber.event(line),
        )
    }

    /** Every field the stall log writes ([EntranceAnimator.Stall.fields]) is kept, its value being of its kind. */
    @Test
    fun `every field of an entrance stall is kept`() {
        val stall = EntranceAnimator.Stall(
            phase = "noFrame", keys = 36, started = false, running = false, attached = true, shown = false,
            windowVisible = false, scale = 0.5f, firstFrameMs = 12L, frames = 0, vsyncs = 4, lateMs = 3L, played = 7,
        )
        val fields = stall.fields().joinToString(",") { (key, value) ->
            "\"$key\":" + if (value is String) "\"$value\"" else value.toString()
        }
        val line = """{"t":3,"e":"entrance_stall",$fields}"""
        assertEquals(line, DumpScrubber.event(line))
    }

    /** #120: a long press with the options in another order is logged as that fact only. */
    @Test
    fun `a long-press reorder keeps only its name, never the key or the option`() {
        assertEquals(
            """{"t":9,"e":"long_press_first"}""",
            DumpScrubber.event("""{"t":9,"e":"long_press_first","key":"a","option":"à","page":"English","count":3}"""),
        )
        assertEquals(emptyMap<String, DumpScrubber.Kind>(), DumpScrubber.FIELDS[PickedFirstOrder.EVENT])
    }

    @Test
    fun `an event not on the list keeps only its time and name`() {
        assertEquals("""{"t":1016,"e":"new_event"}""", DumpScrubber.event(events[16]))
        assertEquals("""{"t":5,"e":"tool_translate"}""", DumpScrubber.event("""{"t":5,"e":"tool_translate"}"""))
    }

    @Test
    fun `a listed field whose value is not of its kind is dropped`() {
        assertEquals(
            """{"t":1,"e":"word","lang":"en"}""",
            DumpScrubber.event("""{"t":1,"e":"word","why":"two words","ms":"12","corrected":"yes","lang":"en"}"""),
        )
    }

    @Test
    fun `a pressed key is kept as its class only`() {
        assertEquals(
            listOf("letter", "space", "digit", "symbol", "delete", "LANG"),
            DumpScrubber.events(events.take(6)).map { Regex("\"k\":\"([^\"]*)\"").find(it)!!.groupValues[1] },
        )
        assertEquals("letter", DumpScrubber.keyClass("ש"))
        assertEquals("letter", DumpScrubber.keyClass("Ж"))
        assertEquals("symbol", DumpScrubber.keyClass(".com"))
        assertEquals("symbol", DumpScrubber.keyClass("🦘"))
        assertEquals("space", DumpScrubber.keyClass(" "))
        assertEquals("enter", DumpScrubber.keyClass("ENTER"))
        assertEquals("shift", DumpScrubber.keyClass("SHIFT"))
        assertEquals("delete", DumpScrubber.keyClass("DELETE_FORWARD"))
    }

    @Test
    fun `a key hidden as a star is kept as the class given beside it (#45)`() {
        assertEquals(
            """{"t":1,"e":"key","k":"letter","mode":"ALPHA","dx":0.1}""",
            DumpScrubber.event("""{"t":1,"e":"key","k":"*","kc":"letter","mode":"ALPHA","dx":0.1}"""),
        )
        assertEquals(
            """{"t":2,"e":"slow_key","k":"digit","ms":90}""",
            DumpScrubber.event("""{"t":2,"e":"slow_key","k":"*","kc":"digit","ms":90}"""),
        )
        assertEquals(
            "a real star key, with no class beside it, stays a symbol",
            """{"t":3,"e":"key","k":"symbol","mode":"SYMBOLS"}""",
            DumpScrubber.event("""{"t":3,"e":"key","k":"*","mode":"SYMBOLS"}"""),
        )
        assertEquals(
            "a class other than letter or digit is not taken",
            """{"t":4,"e":"key","k":"symbol"}""",
            DumpScrubber.event("""{"t":4,"e":"key","k":"*","kc":"hello"}"""),
        )
    }

    @Test
    fun `a line that is not one JSON object is dropped`() {
        assertNull(DumpScrubber.event("""{"t":1,"e":"key","k":"a"... (cut)"""))
        assertNull(DumpScrubber.event("not json"))
        assertNull(DumpScrubber.event("""{"t":1,"e":"Bad Name"}"""))
        assertNull(DumpScrubber.event("""{"t":1}"""))
    }

    @Test
    fun `only the app's own log lines are kept, and of an error only its class and frames`() {
        assertEquals(
            listOf(
                "12-11 10:15:30.123  1234  1234 W ClipStore: clipboard history not read; trying again next time",
                "12-11 10:15:30.123  1234  1234 W ClipStore: org.json.JSONException",
                "12-11 10:15:30.123  1234  1234 W ClipStore: \tat org.json.JSONTokener.syntaxError(JSONTokener.java:452)",
                "12-11 10:15:30.123  1234  1234 W ClipStore: \tat com.github.dm17ryk.smartaikeyboard.ime.ClipStore.read(ClipStore.kt:40)",
                "12-11 10:15:30.123  1234  1234 W ClipStore: Caused by: java.lang.IllegalStateException",
                "12-11 10:15:30.123  1234  1234 W ClipStore: \t... 12 more",
                "12-11 10:15:31.002  1234  1251 I TypegrainLlm: ${DumpScrubber.REMOVED}",
            ),
            DumpScrubber.log(log),
        )
    }

    @Test
    fun `a log tail that starts inside a message keeps none of its text`() {
        val head = "12-11 10:15:30.123  1234  1234 W ClipStore: "
        val tail = log.drop(3) // from "Margarita.Quokka", the rest of the JSONException's message
        val out = DumpScrubber.log(tail)

        assertNoWords(out.joinToString("\n"))
        // its frames do not follow a kept error, so they go too
        assertEquals(head + DumpScrubber.REMOVED, out.first())
        assertEquals(listOf("12-11 10:15:31.002  1234  1251 I TypegrainLlm: ${DumpScrubber.REMOVED}"), out.drop(1))
    }

    @Test
    fun `a log tail that starts inside a message in Russian, Hebrew or emoji keeps none of it`() {
        val head = "12-11 10:15:30.500  1234  1234 W ClipStore: "
        val tail = listOf(
            "${head}Привет, это mysecret",
            "${head}שלום Zebrafish",
            "${head}🦘 pastaword",
            "$head\tat org.json.JSONTokener.syntaxError(JSONTokener.java:452)",
            "${head}Caused by: java.lang.IllegalStateException: Margarita",
        )
        val out = DumpScrubber.log(tail)

        assertNoWords(out.joinToString("\n"))
        assertEquals(listOf(head + DumpScrubber.REMOVED), out)
    }

    @Test
    fun `an app log line with free text in its message keeps no text`() {
        val lines = listOf(
            "12-11 10:15:32.000  1234  1260 I DebugSync: Sent 3 of 4 files: Quokka",
            "12-11 10:15:32.001  1234  1260 E CorrectorRepository: cannot load corrector for Zebrafish",
            "12-11 10:15:32.002  1234  1261 W KeySounds: key sounds of Margarita not written",
            "12-11 10:15:32.002  1234  1261 W KeySounds: java.io.IOException: mysecret",
            "12-11 10:15:32.002  1234  1261 W KeySounds: \tat java.io.File.write(File.java:10)",
        )
        val out = DumpScrubber.log(lines)

        assertNoWords(out.joinToString("\n"))
        assertEquals(
            listOf(
                "12-11 10:15:32.000  1234  1260 I DebugSync: ${DumpScrubber.REMOVED}",
                "12-11 10:15:32.001  1234  1260 E CorrectorRepository: ${DumpScrubber.REMOVED}",
                "12-11 10:15:32.002  1234  1261 W KeySounds: ${DumpScrubber.REMOVED}",
            ),
            out,
        )
    }

    @Test
    fun `the app's fixed log texts are kept with their numbers`() {
        val lines = listOf(
            "12-11 10:15:33.000  1234  1270 I CorrectorRepository: corrector ru: 51234 words, 12 learned, 3 removed, context true, mapped true, in heap false, in 85 ms",
            "12-11 10:15:33.010  1234  1270 W CorrectorRepository: cannot map the compiled word list of ru; reading it into memory",
            "12-11 10:15:33.011  1234  1270 E CorrectorRepository: cannot read the compiled word list of he into memory",
            "12-11 10:15:33.001  1234  1271 I TypegrainLlm: Stopping request 7: thermal status severe",
            "12-11 10:15:33.002  1234  1272 W TokenStore: Token decrypt failed: AEADBadTagException",
            "12-11 10:15:33.003  1234  1273 I CrashRelay: sent 2 crash reports",
            "12-11 10:15:33.004  1234  1274 I TypegrainLlm: Loaded the model (hidden_hot) with 2 threads, context 2048, in 4210 ms",
            "12-11 10:15:33.005  1234  1274 I TypegrainLlm: Released the model (idle)",
            "12-11 10:15:33.006  1234  1274 I TypegrainLlm: Released the model (memory)",
            "12-11 10:15:33.007  1234  1274 I TypegrainLlm: Loaded the model (threads) with 2 threads, context 2048, in 4210 ms",
            "12-11 10:15:33.008  1234  1274 W TypegrainLlm: The native library cannot set the threads; the model loads again instead",
        )
        assertEquals(lines, DumpScrubber.log(lines))
    }

    @Test
    fun `a model load keeps why, how long, how, whether it failed and the memory headroom, nothing else`() {
        val line = """{"t":1,"e":"llm_load","why":"retry","ms":4210,"ctx":2048,"threads":4,"failed":true,"headroom":1536,"path":"/data/Zebrafish.gguf"}"""
        assertEquals(
            """{"t":1,"e":"llm_load","why":"retry","ms":4210,"ctx":2048,"threads":4,"failed":true,"headroom":1536}""",
            DumpScrubber.event(line),
        )
        // The headroom is a number only.
        val text = """{"t":1,"e":"llm_load","why":"ctx","ms":10,"ctx":2048,"threads":4,"failed":false,"headroom":"/data/x"}"""
        assertEquals("""{"t":1,"e":"llm_load","why":"ctx","ms":10,"ctx":2048,"threads":4,"failed":false}""", DumpScrubber.event(text))
    }

    @Test
    fun `frames after a kept error are kept, its message is not`() {
        val head = "12-11 10:15:34.000  1234  1280 E CrashCatcher: "
        val lines = listOf(
            "${head}crash not recorded",
            "${head}java.lang.IllegalStateException: Quokka",
            "${head}Zebrafish on a second line",
            "$head\tat com.github.dm17ryk.smartaikeyboard.feedback.CrashStore.save(CrashStore.kt:12)",
            "${head}Caused by: java.io.IOException: שלום",
            "$head\tat java.io.File.write(File.java:10)",
            "$head\t... 3 more",
        )
        assertEquals(
            listOf(
                "${head}crash not recorded",
                "${head}java.lang.IllegalStateException",
                "$head\tat com.github.dm17ryk.smartaikeyboard.feedback.CrashStore.save(CrashStore.kt:12)",
                "${head}Caused by: java.io.IOException",
                "$head\tat java.io.File.write(File.java:10)",
                "$head\t... 3 more",
            ),
            DumpScrubber.log(lines),
        )
    }

    @Test
    fun `a dump kept before scrubbing loses its words when it is read`() {
        val old = CrashDump.format(state, events, log)
        val file = CrashReport.serialize(CrashInfo(CrashKind.JAVA, 1L, "1.0", "Phone", "keyboard", "X", "trace", old))
        val read = CrashReport.parse(file)!!

        assertNoWords(read.dump)
        assertTrue(read.dump.contains("${CrashDump.EVENTS_TITLE} (${events.size})"))
        assertTrue(read.dump.contains("${CrashDump.LOG_TITLE} (7)"))
        assertTrue(read.dump.startsWith("State\nprocess: keyboard"))
    }

    @Test
    fun `scrubbing twice changes nothing more`() {
        val once = DumpScrubber.dump(CrashDump.format(state, events, log))
        assertEquals(once, DumpScrubber.dump(once))
    }

    // "Anonymous typing stats" (#336): the word-free fields added to word, undo and pick.

    @Test
    fun `a word, an undo and a pick keep their lengths, edits and candidate count, never a letter`() {
        val lines = listOf(
            """{"t":1,"e":"word","typed":"Zebrafis","len":8,"edits":1,"committed":"Zebrafish","corrected":true,"known":false,""" +
                """"candidates":[["Zebrafish","WORD",-1.5,2],["Quokka","WORD",-4,3]],"ms":3,"lang":"en"}""",
            """{"t":2,"e":"undo","committed":"Zebrafish","restored":"Zebrafis","len":8,"edits":1,"learnsIfKept":"Zebrafis","lang":"en"}""",
            """{"t":3,"e":"pick","typed":"Quokk","picked":"Quokka","len":5,"edits":1,"lang":"en"}""",
            """{"t":4,"e":"learn_undo","restored":"Zebrafis","learned":"Zebrafis","lang":"en"}""",
        )
        val out = DumpScrubber.events(lines)
        assertEquals(
            listOf(
                """{"t":1,"e":"word","len":8,"edits":1,"corrected":true,"known":false,"candidates":2,"ms":3,"lang":"en"}""",
                """{"t":2,"e":"undo","len":8,"edits":1,"lang":"en"}""",
                """{"t":3,"e":"pick","len":5,"edits":1,"lang":"en"}""",
                """{"t":4,"e":"learn_undo","lang":"en"}""",
            ),
            out,
        )
        // Past the field names, the language code and true / false, nothing in them is a letter.
        out.forEach { line ->
            val values = Regex("\"[a-zA-Z]+\":").replace(line.replace(Regex("\"e\":\"[a-z_]+\""), ""), "")
                .replace("\"en\"", "").replace("true", "").replace("false", "")
            assertFalse("a letter is left in $line", values.any(Char::isLetter))
        }
    }

    @Test
    fun `a word written as a name keeps the capitalized flag, never the name`() {
        assertEquals(
            listOf("""{"t":1,"e":"word","len":6,"corrected":true,"capitalized":true,"known":true,"lang":"en"}"""),
            DumpScrubber.events(
                listOf("""{"t":1,"e":"word","typed":"zorvia","len":6,"committed":"Zorvia","corrected":true,"capitalized":true,"known":true,"lang":"en"}"""),
            ),
        )
    }

    @Test
    fun `a late check keeps its outcome and number, and the corrector's load time is kept (#285)`() {
        val lines = listOf(
            """{"t":1,"e":"corrector_ready","ms":840,"found":true,"lang":"ru"}""",
            """{"t":2,"e":"word","typed":"Zebrafis","n":7,"len":8,"committed":"Zebrafish","corrected":true,"checked":true,"late":"fixed","lang":"en"}""",
        )
        assertEquals(
            listOf(
                """{"t":1,"e":"corrector_ready","ms":840,"found":true,"lang":"ru"}""",
                """{"t":2,"e":"word","n":7,"len":8,"corrected":true,"checked":true,"late":"fixed","lang":"en"}""",
            ),
            DumpScrubber.events(lines),
        )
    }

    @Test
    fun `whether a language is kept for a switch back and the heap's limit are kept (#625)`() {
        val line = """{"t":1,"e":"corrector_ready","ms":0,"found":true,"spare":true,"heapMb":256,"lang":"ru"}"""
        assertEquals(listOf(line), DumpScrubber.events(listOf(line)))
    }

    @Test
    fun `a merge keeps its parts' lengths only when every one is a length, and a contraction its word's length`() {
        assertEquals(
            listOf(
                """{"t":1,"e":"merge","lens":[2,4],"slip":"SPACE_FOR_LETTER","lang":"ru"}""",
                """{"t":2,"e":"merge","lang":"ru"}""",
                """{"t":3,"e":"merge","lang":"ru"}""",
                """{"t":4,"e":"contraction","len":1,"slip":"NEIGHBOUR","slipAt":0,"lang":"en"}""",
            ),
            DumpScrubber.events(
                listOf(
                    """{"t":1,"e":"merge","parts":["пр","ивет"],"merged":"привет","lens":[2,4],"slip":"SPACE_FOR_LETTER","lang":"ru"}""",
                    """{"t":2,"e":"merge","lens":["пр",4],"lang":"ru"}""",
                    """{"t":3,"e":"merge","lens":[1,1,1,1,1,1,1,1,1],"lang":"ru"}""",
                    """{"t":4,"e":"contraction","typed":"o'm","committed":"i'm","len":1,"slip":"NEIGHBOUR","slipAt":0,"lang":"en"}""",
                ),
            ),
        )
    }

    // "Also send corrected words" (#336): Mode.WORDS keeps common dictionary words of corrections only.

    /** The common words of the tests' dictionaries. */
    private val common = DumpScrubber.CommonWords { lang, word ->
        when (lang) {
            "en" -> word in setOf("form", "from", "the", "they", "then", "in", "to", "into", "don't")
            "ru" -> word in setOf("привет", "пока")
            else -> false
        }
    }

    private fun words(line: String) = DumpScrubber.event(line, DumpScrubber.Mode.WORDS, common)

    @Test
    fun `a correction between two common words keeps both, and the common candidates`() {
        assertEquals(
            """{"t":1,"e":"word","typed":"form","committed":"from","corrected":true,""" +
                """"candidates":[["from","WORD",-1.5,1],["form","WORD",-2,0],[8,"COMPLETION",-6,2]],"lang":"en"}""",
            words(
                """{"t":1,"e":"word","typed":"form","context":"the","committed":"from","corrected":true,""" +
                    """"candidates":[["from","WORD",-1.5,1],["form","WORD",-2,0],["formulas","COMPLETION",-6,2],["forum","WORD",-7,1]],"lang":"en"}""",
            ),
        )
        assertEquals("""{"t":2,"e":"pick","typed":"привет","picked":"пока","lang":"ru"}""", words("""{"t":2,"e":"pick","typed":"привет","picked":"пока","lang":"ru"}"""))
        assertEquals(
            """{"t":3,"e":"contraction","typed":4,"committed":"don't","lang":"en"}""",
            words("""{"t":3,"e":"contraction","typed":"dont","committed":"don't","lang":"en"}"""),
        )
    }

    @Test
    fun `an uncommon word, a name, a number, an address and a link become their length`() {
        listOf("zebrafish", "From", "Paris", "1234", "fr0m", "me@x.io", "x.io/the", "tHe", "the1").forEach { typed ->
            val out = words("""{"t":1,"e":"word","typed":"$typed","committed":"the","corrected":true,"lang":"en"}""")!!
            // A capital hides the event's other words too: "the" may stand for the name typed.
            val committed = if (typed.any(Char::isUpperCase)) "3" else "\"the\""
            assertEquals("$typed: $out", """{"t":1,"e":"word","typed":${typed.length},"committed":$committed,"corrected":true,"lang":"en"}""", out)
        }
        // A word common in another language is not common in this one; without a language, no word is.
        assertEquals("""{"t":2,"e":"undo","committed":6,"restored":4}""", words("""{"t":2,"e":"undo","committed":"привет","restored":"пока"}"""))
        assertEquals(
            """{"t":3,"e":"undo","committed":6,"restored":4,"lang":"en"}""",
            words("""{"t":3,"e":"undo","committed":"привет","restored":"пока","lang":"en"}"""),
        )
        // Words split by spaces are judged one by one; a capital in one hides the others too.
        assertEquals(
            """{"t":4,"e":"learn_undo","restored":["in",9],"lang":"en"}""",
            words("""{"t":4,"e":"learn_undo","restored":"in zebrafish","lang":"en"}"""),
        )
        assertEquals(
            """{"t":4,"e":"learn_undo","restored":[2,5],"lang":"en"}""",
            words("""{"t":4,"e":"learn_undo","restored":"in Paris","lang":"en"}"""),
        )
        assertEquals(
            """{"t":5,"e":"merge","parts":["in",2],"merged":"into","lang":"en"}""",
            words("""{"t":5,"e":"merge","parts":["in","tp"],"context":"they","merged":"into","lang":"en"}"""),
        )
        // A split by the next word (#190) keeps its words when made, never the next word or the context;
        // weighed and kept, it keeps none, as a word left as typed. Without words, only its figures.
        val split = """{"t":6,"e":"split_back","typed":"into","split":"in to","next":"the","context":"they","lead":7.5,"made":true,"n":3,"lang":"en"}"""
        assertEquals("""{"t":6,"e":"split_back","typed":"into","split":["in","to"],"lead":7.5,"made":true,"n":3,"lang":"en"}""", words(split))
        assertEquals(
            """{"t":7,"e":"split_back","lead":1.5,"made":false,"why":"margin","lang":"en"}""",
            words("""{"t":7,"e":"split_back","typed":"into","split":"in to","next":"the","lead":1.5,"made":false,"why":"margin","lang":"en"}"""),
        )
        assertEquals("""{"t":6,"e":"split_back","lead":7.5,"made":true,"n":3,"lang":"en"}""", DumpScrubber.event(split))
        // The word before read again by the word after it (#495): its words only when changed, as a split.
        val recheck = """{"t":8,"e":"recheck","typed":"th","committed":"the","next":"violin","context":"of","lead":13.4,"evidence":6.7,"of":2,"len":2,"made":true,"how":"auto","n":4,"lang":"en"}"""
        assertEquals(
            """{"t":8,"e":"recheck","typed":2,"committed":"the","lead":13.4,"evidence":6.7,"of":2,"len":2,"made":true,"how":"auto","n":4,"lang":"en"}""",
            words(recheck),
        )
        assertEquals(
            """{"t":9,"e":"recheck","lead":9.5,"evidence":4.8,"of":2,"len":2,"made":false,"how":"offer","lang":"en"}""",
            words("""{"t":9,"e":"recheck","typed":"th","committed":"the","next":"morning","context":"in","lead":9.5,"evidence":4.8,"of":2,"len":2,"made":false,"how":"offer","lang":"en"}"""),
        )
        assertEquals(
            """{"t":8,"e":"recheck","lead":13.4,"evidence":6.7,"of":2,"len":2,"made":true,"how":"auto","n":4,"lang":"en"}""",
            DumpScrubber.event(recheck),
        )
    }

    @Test
    fun `an event with a capital, or the learner's flag for one, sends every word as its length`() {
        // "Mark" edited to "Park": the learner logs its words in lower case, with the flag.
        assertEquals(
            """{"t":1,"e":"learn_fix","typed":4,"committed":4,"final":4,"corrected":false,"lang":"en"}""",
            words("""{"t":1,"e":"learn_fix","typed":"then","committed":"then","final":"they","corrected":false,"capital":true,"lang":"en"}"""),
        )
        assertEquals(
            """{"t":2,"e":"learn_revert","typed":4,"corrected":4,"lang":"en"}""",
            words("""{"t":2,"e":"learn_revert","typed":"then","corrected":"they","capital":true,"lang":"en"}"""),
        )
        // A flag that is not plainly false counts as true; false leaves the common words.
        assertEquals(
            """{"t":3,"e":"learn_revert","typed":4,"corrected":4,"lang":"en"}""",
            words("""{"t":3,"e":"learn_revert","typed":"then","corrected":"they","capital":"no","lang":"en"}"""),
        )
        assertEquals(
            """{"t":4,"e":"learn_revert","typed":"then","corrected":"they","lang":"en"}""",
            words("""{"t":4,"e":"learn_revert","typed":"then","corrected":"they","capital":false,"lang":"en"}"""),
        )
        // A capital typed hides the lower-case candidates and the committed word too ("mark" for "Mrak");
        // the candidates' kinds, in capitals, are no capital of a word.
        assertEquals(
            """{"t":5,"e":"word","typed":4,"committed":4,"corrected":true,"candidates":[[4,"WORD",-1,1]],"lang":"en"}""",
            words("""{"t":5,"e":"word","typed":"Tehn","committed":"then","corrected":true,"candidates":[["then","WORD",-1,1]],"lang":"en"}"""),
        )
        assertEquals(
            """{"t":6,"e":"word","typed":"form","committed":"from","corrected":true,"candidates":[["from","WORD",-1,1]],"lang":"en"}""",
            words("""{"t":6,"e":"word","typed":"form","committed":"from","corrected":true,"candidates":[["from","WORD",-1,1]],"lang":"en"}"""),
        )
        // The word number stays, at both levels.
        assertEquals(
            """{"t":7,"e":"learn_fix","typed":4,"committed":4,"final":4,"corrected":true,"n":12,"lang":"en"}""",
            words("""{"t":7,"e":"learn_fix","typed":"then","committed":"they","final":"them","corrected":true,"capital":true,"n":12,"lang":"en"}"""),
        )
        assertEquals(
            """{"t":7,"e":"learn_fix","corrected":true,"n":12,"lang":"en"}""",
            DumpScrubber.event("""{"t":7,"e":"learn_fix","typed":"then","committed":"they","final":"them","corrected":true,"capital":true,"n":12,"lang":"en"}"""),
        )
    }

    @Test
    fun `a word not corrected keeps no word, even a common one`() {
        assertEquals(
            """{"t":1,"e":"word","corrected":false,"candidates":1,"lang":"en"}""",
            words("""{"t":1,"e":"word","typed":"the","context":"in","committed":"the","corrected":false,"candidates":[["the","WORD",-1,0]],"lang":"en"}"""),
        )
    }

    @Test
    fun `image clip allows only numeric dimensions and size`() {
        assertEquals(
            """{"t":1,"e":"image_clip","width":800,"height":600,"bytes":3500}""",
            DumpScrubber.event("""{"t":1,"e":"image_clip","width":800,"height":600,"bytes":3500,"uri":"private","file":"private","content":"private"}"""),
        )
    }

    @Test
    fun `the times of a copy keep their numbers and nothing else`() {
        assertEquals(
            """{"t":1,"e":"clip_times","read":320,"show":4}""",
            DumpScrubber.event("""{"t":1,"e":"clip_times","read":320,"show":4,"text":"private"}"""),
        )
        assertEquals(
            """{"t":1,"e":"clip_saved","ms":12}""",
            DumpScrubber.event("""{"t":1,"e":"clip_saved","ms":12,"text":"private"}"""),
        )
    }

    @Test
    fun `context, field text, shown words, phrases, the clipboard and the app never survive, even when every word is common`() {
        val everyWord = DumpScrubber.CommonWords { _, _ -> true }
        val lower = listOf(
            """{"t":1,"e":"word","typed":"the","context":"mysecret","committed":"then","corrected":true,"lang":"en"}""",
            """{"t":2,"e":"suggest","word":"mysecret","shown":["mysecret","pastaword"],"auto":"mysecret","phrase":"pastaword","lang":"en"}""",
            """{"t":3,"e":"text","why":"finish","app":"whatsapp","text":"mysecret pastaword"}""",
            """{"t":4,"e":"clip_paste","chars":9,"text":"mysecret"}""",
            """{"t":5,"e":"phrase","phrase":"pastaword","lang":"en"}""",
            """{"t":6,"e":"merge","parts":["the","y"],"context":"mysecret","merged":"they","lang":"en"}""",
            """{"t":7,"e":"field","app":"whatsapp","inputType":1}""",
        )
        val out = (lower + events).mapNotNull { DumpScrubber.event(it, DumpScrubber.Mode.WORDS, everyWord) }.joinToString("\n")
        listOf("mysecret", "pastaword", "whatsapp").forEach { assertFalse("\"$it\" is left in:\n$out", out.contains(it)) }
        // Capitalised words, the scrubbed events' names and the emoji: none of the shared test words either.
        assertNoWords(out)
        assertTrue(out.contains(""""typed":"the","committed":"then""""))
        // The suggestions shown on the strip never go: a suggest event keeps no word at any level.
        assertEquals("""{"t":2,"e":"suggest","lang":"en"}""", DumpScrubber.event(lower[1], DumpScrubber.Mode.WORDS, everyWord))
    }

    @Test
    fun `a correction keeps at most three candidates, and only common ones`() {
        val line = """{"t":1,"e":"word","typed":"form","committed":"from","corrected":true,""" +
            """"candidates":[["from","WORD",-1,0],["forum","WORD",-2,0],["fort","WORD",-3,0],["fork","WORD",-4,0]],"lang":"en"}"""
        val everyWord = DumpScrubber.CommonWords { _, _ -> true }
        val out = DumpScrubber.event(line, DumpScrubber.Mode.WORDS, everyWord)!!
        assertTrue(out, out.contains(""""candidates":[["from","WORD",-1,0],["forum","WORD",-2,0],["fort","WORD",-3,0]]"""))
        assertFalse(out, out.contains("fork"))
    }

    @Test
    fun `scrubbing words twice changes nothing more, and the anonymous level drops them all`() {
        val line = """{"t":1,"e":"word","typed":"form","committed":"from","corrected":true,"candidates":[["from","WORD",-1.5,1],["Paris","NAME",-9,2]],"lang":"en"}"""
        val once = words(line)!!
        assertEquals(once, words(once))
        assertEquals(once, DumpScrubber.event(once, DumpScrubber.Mode.WORDS, DumpScrubber.CommonWords { _, _ -> true }))
        assertEquals("""{"t":1,"e":"word","corrected":true,"candidates":2,"lang":"en"}""", DumpScrubber.event(once))
    }

    @Test
    fun `a correction into several words keeps them through the second scrub, each checked again`() {
        val line = """{"t":1,"e":"word","typed":"alot","committed":"a lot","corrected":true,""" +
            """"candidates":[["a lot","SPLIT",-1,1],["a Paris","SPLIT",-2,1]],"lang":"en"}"""
        val common = DumpScrubber.CommonWords { _, w -> w in setOf("a", "lot") }
        val once = DumpScrubber.event(line, DumpScrubber.Mode.WORDS, common)!!
        assertEquals(
            """{"t":1,"e":"word","typed":4,"committed":["a","lot"],"corrected":true,""" +
                """"candidates":[[["a","lot"],"SPLIT",-1,1],[["a",5],"SPLIT",-2,1]],"lang":"en"}""",
            once,
        )
        // Sent: scrubbed again with every word taken as checked when written.
        val everyWord = DumpScrubber.CommonWords { _, _ -> true }
        assertEquals(once, DumpScrubber.event(once, DumpScrubber.Mode.WORDS, everyWord))
        assertEquals(once, DumpScrubber.event(once, DumpScrubber.Mode.WORDS, common))
        // A list scrubbed before is still checked word by word: a name, a capital, a link or a nested
        // list never passes, and a word that is not a length or a lower-case word drops the field.
        assertEquals(
            """{"t":2,"e":"word","committed":[5,3],"corrected":true,"lang":"en"}""",
            DumpScrubber.event("""{"t":2,"e":"word","committed":["Paris","lot"],"corrected":true,"lang":"en"}""", DumpScrubber.Mode.WORDS, everyWord),
        )
        for (bad in listOf("""["a b","lot"]""", """[["a"],"lot"]""", """[true,"lot"]""", """[12345,"lot"]""")) {
            assertEquals(
                bad,
                """{"t":3,"e":"word","corrected":true,"lang":"en"}""",
                DumpScrubber.event("""{"t":3,"e":"word","committed":$bad,"corrected":true,"lang":"en"}""", DumpScrubber.Mode.WORDS, everyWord),
            )
        }
        // A merge's parts, one of several words, the same.
        val merge = DumpScrubber.event("""{"t":4,"e":"merge","parts":["a lot","in"],"merged":"alotin","lang":"en"}""", DumpScrubber.Mode.WORDS, common)!!
        assertEquals(merge, DumpScrubber.event(merge, DumpScrubber.Mode.WORDS, everyWord))
    }

    @Test
    fun `a file's start keeps the app version, and nothing that is not one`() {
        assertEquals(
            """{"t":1,"e":"log_start","maker":"Google","android":35,"app":"1.2.3 (build 10203)"}""",
            DumpScrubber.event("""{"t":1,"e":"log_start","maker":"Google","model":"Pixel 9","android":35,"app":"1.2.3 (build 10203)"}"""),
        )
        for (bad in listOf("my secret", "1.0 (build 1) text", "Paris", "1.0\n(build 1)")) {
            assertEquals(bad, """{"t":1,"e":"log_start"}""", DumpScrubber.event("""{"t":1,"e":"log_start","app":"${bad.replace("\n", "\\n")}"}"""))
        }
    }
}
