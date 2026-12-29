package com.github.dm17ryk.smartaikeyboard.engine.pack

/** Why a manifest or a catalogue is refused; their readers throw it and turn it into [ManifestResult.Broken] or [CatalogResult.Broken]. */
internal class Refused(message: String) : Exception(message)

/**
 * The fields of one JSON object, read one by one: [finish] then refuses every field no one read,
 * so a field this schema does not know is an error, never ignored. [path] names the object in errors.
 */
internal class StrictFields(val path: String, private val map: Map<String, Any?>) {
    private val read = HashSet<String>()

    fun fail(key: String, problem: String): Nothing = throw Refused("$path.$key: $problem")

    fun has(key: String): Boolean = key in map

    /** The raw value of [key] (null for JSON null), marking it read. */
    fun raw(key: String): Any? {
        read += key
        return map[key]
    }

    fun string(key: String, maxLength: Int): String =
        optString(key, maxLength) ?: fail(key, "missing")

    /** A non-blank string of at most [maxLength] chars with no control characters; null when absent. */
    fun optString(key: String, maxLength: Int): String? {
        if (!has(key)) return null
        val value = raw(key) as? String ?: fail(key, "not a string")
        if (value.isBlank()) fail(key, "empty")
        if (value.length > maxLength) fail(key, "longer than $maxLength")
        if (value.any { it < ' ' || it == '\u007F' }) fail(key, "has a control character")
        return value
    }

    fun int(key: String, range: IntRange): Int = optInt(key, range) ?: fail(key, "missing")

    fun optInt(key: String, range: IntRange): Int? {
        if (!has(key)) return null
        val value = raw(key) as? Long ?: fail(key, "not a whole number")
        if (value !in range.first.toLong()..range.last.toLong()) fail(key, "$value is not in $range")
        return value.toInt()
    }

    fun long(key: String, range: LongRange): Long {
        if (!has(key)) fail(key, "missing")
        val value = raw(key) as? Long ?: fail(key, "not a whole number")
        if (value !in range) fail(key, "$value is not in $range")
        return value
    }

    fun optBoolean(key: String): Boolean? {
        if (!has(key)) return null
        return raw(key) as? Boolean ?: fail(key, "not true or false")
    }

    /** A list of at most [maxSize] strings, each as [optString] and passing [check] (null: fine, else the problem). */
    fun stringList(key: String, maxSize: Int, maxLength: Int, check: (String) -> String? = { null }): List<String>? {
        if (!has(key)) return null
        val list = raw(key) as? List<*> ?: fail(key, "not a list")
        if (list.size > maxSize) fail(key, "more than $maxSize entries")
        if (list.size != list.toSet().size) fail(key, "has an entry twice")
        return list.mapIndexed { i, item ->
            val s = item as? String ?: fail("$key[$i]", "not a string")
            if (s.isBlank()) fail("$key[$i]", "empty")
            if (s.length > maxLength) fail("$key[$i]", "longer than $maxLength")
            if (s.any { it.isWhitespace() || it < ' ' }) fail("$key[$i]", "has a space or a control character")
            check(s)?.let { fail("$key[$i]", it) }
            s
        }
    }

    /** The object at [key] as [StrictFields]; null when absent. */
    fun optObject(key: String): StrictFields? {
        if (!has(key)) return null
        val value = raw(key) as? Map<*, *> ?: fail(key, "not an object")
        @Suppress("UNCHECKED_CAST")
        return StrictFields("$path.$key", value as Map<String, Any?>)
    }

    /** The keys of this object, for objects that are maps (files, longPress); all count as read. */
    fun entries(): Map<String, Any?> {
        read += map.keys
        return map
    }

    fun finish() {
        val unknown = map.keys - read
        if (unknown.isNotEmpty()) throw Refused("$path: unknown field '${unknown.first()}'")
    }
}
