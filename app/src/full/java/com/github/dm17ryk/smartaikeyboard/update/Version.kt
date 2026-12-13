package com.github.dm17ryk.smartaikeyboard.update

/**
 * A release version as release.yml tags it (#335): `MAJOR.MINOR.PATCH` with an optional pre-release
 * suffix such as `-beta.1`, ordered the way SemVer 2.0 orders versions. Build metadata (`+...`) is
 * read and ignored. Pure, so it is tested on the JVM.
 */
data class Version(val major: Int, val minor: Int, val patch: Int, val pre: List<String> = emptyList()) : Comparable<Version> {

    /** A pre-release (`-beta.1`, `-rc.2`, `-dev`): it comes before the release of the same numbers. */
    val isPrerelease: Boolean get() = pre.isNotEmpty()

    override fun compareTo(other: Version): Int {
        compareValuesBy(this, other, Version::major, Version::minor, Version::patch).let { if (it != 0) return it }
        // A release comes after every pre-release of its numbers.
        if (pre.isEmpty() || other.pre.isEmpty()) return other.pre.size.coerceAtMost(1) - pre.size.coerceAtMost(1)
        for (i in 0 until minOf(pre.size, other.pre.size)) {
            val c = compareIdentifiers(pre[i], other.pre[i])
            if (c != 0) return c
        }
        // All the shared identifiers are equal: the longer list comes after.
        return pre.size.compareTo(other.pre.size)
    }

    override fun toString(): String = "$major.$minor.$patch" + if (pre.isEmpty()) "" else pre.joinToString(".", "-")

    companion object {
        private val PATTERN = Regex("""v?(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)(?:-([0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*))?(?:\+[0-9A-Za-z.-]+)?""")

        /** [text] as a version (a tag such as `v0.1.0-beta.1`, or a version name); null when it is none. */
        fun parse(text: String): Version? {
            val m = PATTERN.matchEntire(text.trim()) ?: return null
            val numbers = (1..3).map { m.groupValues[it].toIntOrNull() ?: return null }
            val pre = m.groupValues[4].takeIf { it.isNotEmpty() }?.split('.').orEmpty()
            // A numeric identifier has no leading zero (SemVer 2.0, item 9).
            if (pre.any { it.all(Char::isDigit) && it.length > 1 && it.startsWith('0') }) return null
            return Version(numbers[0], numbers[1], numbers[2], pre)
        }

        /** Numeric identifiers compare as numbers and come before alphanumeric ones, which compare as ASCII text. */
        private fun compareIdentifiers(a: String, b: String): Int {
            val an = a.all(Char::isDigit)
            val bn = b.all(Char::isDigit)
            return when {
                an && bn -> a.length.compareTo(b.length).takeIf { it != 0 } ?: a.compareTo(b)
                an -> -1
                bn -> 1
                else -> a.compareTo(b)
            }
        }
    }
}
