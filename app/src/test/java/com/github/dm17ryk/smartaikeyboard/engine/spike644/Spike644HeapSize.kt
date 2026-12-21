package com.github.dm17ryk.smartaikeyboard.engine.spike644

import java.lang.reflect.Field
import java.lang.reflect.Modifier
import java.util.IdentityHashMap

/**
 * Spike #644: deep (retained-by-reachability) size of an object graph, like JOL's GraphLayout, by
 * reflection. Objects already counted by this walker count once: walk the parts of a structure in
 * order and each part gets what it alone adds.
 *
 * Two layouts:
 * - [Layout.JVM]: HotSpot 64-bit with compressed oops and class pointers (the test JVM): 12-byte
 *   object header, 16-byte array header, 4-byte references, 8-byte alignment; a String is an object
 *   plus a separate byte[] (Latin-1, or UTF-16 for Cyrillic and Hebrew).
 * - [Layout.ART]: Android's runtime, approximated: 8-byte object header, 12-byte array header (16 for
 *   long and double arrays), 4-byte references, 8-byte alignment; a String keeps its characters
 *   inline (compressed to 1 byte for ASCII, 2 bytes otherwise), with no separate array.
 *
 * Needs --add-opens for java.base's java.lang and java.util packages (build.gradle.kts on the spike branch).
 */
class Spike644HeapSize(private val layout: Layout) {

    enum class Layout(val header: Int, val arrayHeader: Int, val wideArrayHeader: Int) {
        JVM(12, 16, 16),
        ART(8, 12, 16),
    }

    private val seen = IdentityHashMap<Any, Boolean>()

    /** Marks [o] and all it reaches as counted, without counting it. */
    fun exclude(o: Any?) { size(o) }

    /** What [o] adds to what this walker has counted so far. */
    fun size(o: Any?): Long {
        if (o == null) return 0
        var total = 0L
        val stack = ArrayDeque<Any>()
        push(o, stack)
        while (stack.isNotEmpty()) total += shallowAndPush(stack.removeLast(), stack)
        return total
    }

    private fun push(o: Any?, stack: ArrayDeque<Any>) {
        if (o == null || seen.containsKey(o) || skip(o)) return
        seen[o] = true
        stack.addLast(o)
    }

    private fun skip(o: Any): Boolean =
        o is Class<*> || o is ClassLoader || o is Thread || o is java.lang.reflect.Member ||
            o is Enum<*> || (o is Int && o in -128..127) || o is Boolean || o is Unit ||
            o.javaClass.name.let { it.startsWith("sun.") || it.startsWith("jdk.internal.") }

    private fun align(n: Long) = (n + 7) / 8 * 8

    private fun shallowAndPush(o: Any, stack: ArrayDeque<Any>): Long {
        val c = o.javaClass
        if (c.isArray) {
            val type = c.componentType
            val len = java.lang.reflect.Array.getLength(o)
            if (!type.isPrimitive) {
                @Suppress("UNCHECKED_CAST")
                for (e in o as Array<Any?>) push(e, stack)
                return align(layout.arrayHeader + 4L * len)
            }
            val elem = primitiveSize(type)
            val header = if (elem == 8) layout.wideArrayHeader else layout.arrayHeader
            return align(header + elem.toLong() * len)
        }
        if (o is String && layout == Layout.ART) {
            val wide = o.any { it.code > 0x7f }
            return align(16L + o.length * (if (wide) 2 else 1))
        }
        var fieldBytes = 0L
        for (f in fieldsOf(c)) {
            if (f.type.isPrimitive) { fieldBytes += primitiveSize(f.type); continue }
            fieldBytes += 4
            try {
                push(f.get(o), stack)
            } catch (e: Exception) {
                // An inaccessible field (a module not opened): counted as a reference only.
            }
        }
        return align(layout.header + fieldBytes)
    }

    private fun primitiveSize(t: Class<*>): Int = when (t) {
        java.lang.Long.TYPE, java.lang.Double.TYPE -> 8
        java.lang.Integer.TYPE, java.lang.Float.TYPE -> 4
        java.lang.Short.TYPE, java.lang.Character.TYPE -> 2
        else -> 1
    }

    private fun fieldsOf(c: Class<*>): List<Field> = FIELDS.getOrPut(c) {
        val out = ArrayList<Field>()
        var k: Class<*>? = c
        while (k != null && k != Any::class.java) {
            for (f in k.declaredFields) {
                if (Modifier.isStatic(f.modifiers)) continue
                try { f.isAccessible = true } catch (e: Exception) { /* counted as a reference */ }
                out += f
            }
            k = k.superclass
        }
        out
    }

    companion object {
        private val FIELDS = HashMap<Class<*>, List<Field>>()

        /** Reads a field of [o] by name (private Kotlin properties included), for the breakdown. */
        fun field(o: Any, name: String): Any? {
            var k: Class<*>? = o.javaClass
            while (k != null) {
                k.declaredFields.firstOrNull { it.name == name }?.let { it.isAccessible = true; return it.get(o) }
                k = k.superclass
            }
            error("${o.javaClass.name} has no field $name")
        }

        fun fieldNames(o: Any): List<String> {
            val out = ArrayList<String>()
            var k: Class<*>? = o.javaClass
            while (k != null && k != Any::class.java) {
                k.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.forEach { out += it.name }
                k = k.superclass
            }
            return out
        }

        /** Used heap after a few full collections, in bytes. */
        fun usedAfterGc(): Long {
            val rt = Runtime.getRuntime()
            var last = Long.MAX_VALUE
            repeat(6) {
                System.gc()
                Thread.sleep(60)
                val used = rt.totalMemory() - rt.freeMemory()
                if (used >= last && it >= 2) return used
                last = minOf(last, used)
            }
            return last
        }
    }
}
