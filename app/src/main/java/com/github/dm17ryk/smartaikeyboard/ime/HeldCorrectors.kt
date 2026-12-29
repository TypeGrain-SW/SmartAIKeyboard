package com.github.dm17ryk.smartaikeyboard.ime

import com.github.dm17ryk.smartaikeyboard.engine.Corrector

/**
 * The correctors kept loaded beside the one in use ([CorrectorRepository], #976), the one used last first, those
 * loaded ahead and not used yet at the end. The caller guards it with its lock.
 */
internal class HeldCorrectors {
    private class Held(val lang: String, val corrector: Corrector)

    private val held = ArrayList<Held>()

    val size: Int get() = held.size
    val isEmpty: Boolean get() = held.isEmpty()
    val langs: List<String> get() = held.map { it.lang }

    operator fun contains(lang: String): Boolean = held.any { it.lang == lang }
    operator fun get(lang: String): Corrector? = held.firstOrNull { it.lang == lang }?.corrector
    fun all(): List<Corrector> = held.map { it.corrector }

    /** [lang] was just left: it is the one used last. */
    fun addUsed(lang: String, corrector: Corrector) {
        remove(lang)
        held.add(0, Held(lang, corrector))
    }

    /** [lang] was loaded ahead: it goes before any that was used. */
    fun addUnused(lang: String, corrector: Corrector) {
        remove(lang)
        held.add(Held(lang, corrector))
    }

    fun remove(lang: String): Corrector? {
        val i = held.indexOfFirst { it.lang == lang }
        return if (i < 0) null else held.removeAt(i).corrector
    }

    /** Lets the one used least go and gives it; [spared], whose word is still open (#964), only when no other is left. */
    fun dropLeastUsed(spared: String?): Pair<String, Corrector>? {
        val i = held.indexOfLast { it.lang != spared }.takeIf { it >= 0 } ?: held.lastIndex
        return if (i < 0) null else held.removeAt(i).let { it.lang to it.corrector }
    }

    fun clear() = held.clear()
}
