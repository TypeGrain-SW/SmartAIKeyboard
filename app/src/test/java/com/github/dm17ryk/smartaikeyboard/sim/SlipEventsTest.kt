package com.github.dm17ryk.smartaikeyboard.sim

import com.github.dm17ryk.smartaikeyboard.AppSources
import com.github.dm17ryk.smartaikeyboard.ui.DynamicKeyboardView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every event the app logs, and every special key, has a known use in the slip fit ([SlipEvents]). */
class SlipEventsTest {

    /** The event names the app's sources log: exact names, and the fixed starts of names made at run time. */
    private class Logged(val names: Set<String>, val prefixes: Set<String>, val problems: List<String>)

    private fun scan(): Logged {
        val names = HashSet<String>()
        val prefixes = HashSet<String>()
        val problems = ArrayList<String>()
        // Every build's sources (#180): src/main, src/full and src/play.
        for (file in AppSources.files()) {
            val text = file.readText(Charsets.UTF_8)
            for (call in CALL.findAll(text)) {
                val arg = firstArgument(text, call.range.last + 1)
                val literals = LITERAL.findAll(arg).toList()
                literals.forEach { m -> if (m.groupValues[2] == "\"") names += m.groupValues[1] else prefixes += m.groupValues[1] }
                // The session's and the learner's events reach DebugLog through a forwarding lambda.
                if (literals.isEmpty() && call.value.startsWith("DebugLog") && arg.trim() != "event") {
                    problems += "${file.name}: an event named by '${arg.trim()}', not by a string"
                }
            }
            if (file.name == "DebugLog.kt") START.findAll(text).forEach { names += it.groupValues[1] }
        }
        return Logged(names, prefixes, problems)
    }

    /** The text of the first argument of the call whose '(' ends right before [from]. */
    private fun firstArgument(text: String, from: Int): String {
        var depth = 0
        var i = from
        while (i < text.length) {
            val c = text[i]
            if (depth == 0 && (c == ',' || c == ')')) break
            if (c == '(') depth++ else if (c == ')') depth--
            i++
        }
        return text.substring(from, i)
    }

    @Test
    fun `every event the app logs has a use in the slip fit`() {
        val logged = scan()
        assertEquals(emptyList<String>(), logged.problems)
        // The scan finds the events it must: it is not reading the wrong place.
        assertTrue(logged.names.containsAll(listOf("key", "word", "field", "pick", "undo", "learn_fix", "log_start")))
        assertEquals("events with no use in SlipEvents: $HOW_TO_ADD", emptySet<String>(), logged.names.filter { SlipEvents.use(it) == null }.toSet())
        assertEquals("name starts with no use in SlipEvents.PREFIXES: $HOW_TO_ADD", emptySet<String>(), logged.prefixes - SlipEvents.PREFIXES.keys)
        assertEquals("uses of events the app no longer logs", emptySet<String>(), SlipEvents.EVENTS.keys - logged.names)
    }

    @Test
    fun `every special key has a use in the slip fit`() {
        val keys = DynamicKeyboardView.SpecialKey.entries.map { it.name }.toSet()
        assertEquals(keys, SlipEvents.SPECIAL_KEYS.keys)
    }

    @Test
    fun `the slip fit handles every event as its table says`() {
        // An event marked as a claim or a take-back that the walk does not handle stops the fit.
        val events = SlipEvents.EVENTS.keys.mapIndexed { i, name -> mapOf<String, Any?>("e" to name, "t" to i.toDouble()) }
        SlipFit(SimTools.phoneLayouts()).fit(listOf(events))
    }

    @Test
    fun `a digit key the log hides as a star ends a word like the digit it was (#662)`() {
        // The full log writes every digit key as k="*", kc="digit"; the fit reads k only.
        assertEquals(SlipEvents.keyUse("5", "ALPHA"), SlipEvents.keyUse("*", "ALPHA"))
        assertEquals(SlipEvents.keyUse("digit", "ALPHA"), SlipEvents.keyUse("*", "NUM"))
        assertEquals(SlipEvents.KeyUse.END, SlipEvents.keyUse("*", "ALPHA"))
    }

    private companion object {
        /** What the author of a new event does: the failure names the events, this says where they go. */
        const val HOW_TO_ADD = "add each to EVENTS and the table in app/src/test/.../sim/SlipEvents.kt: " +
            "IGNORED when it never changes the text being typed (settings, panel looks, timing, app health), " +
            "RESET when it puts text in, replaces or moves away from the word being typed; a new kind of " +
            "correction or take-back also needs its case in SlipFit's walk"
        /** A call that logs an event; `trace` is the session's and the learner's hook to DebugLog, `logEvent` the keyboard's (#336). */
        val CALL = Regex("""DebugLog\.event\(|DebugLog\.textFreeEvent\(|(?<![.\w])(?:trace|logEvent)\(""")
        /** An event name: a whole string ("word"), or the start of one made at run time ("settings_${...}"). */
        val LITERAL = Regex(""""([a-z_]+)("|\$\{)""")
        /** The event DebugLog writes itself at the start of every file. */
        val START = Regex("""line\("([a-z_]+)"""")
    }
}
