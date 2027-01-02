package com.github.dm17ryk.smartaikeyboard.ui

import android.icu.lang.UCharacter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** The app's icons on Android 7 and 8, whose font lacks the newer emoji (#1254). */
@RunWith(RobolectricTestRunner::class)
class OldPhoneIconsTest {

    @Test
    fun `an icon the phone draws stays`() {
        OldPhoneIcons.SPARES.keys.forEach { assertEquals(it, OldPhoneIcons.shown(it) { true }) }
        assertEquals("🧪 3 to test · About", OldPhoneIcons.shown("🧪 3 to test · About") { true })
    }

    @Test
    fun `an icon the phone cannot draw gives way to its spare, alone and in a line`() {
        OldPhoneIcons.SPARES.forEach { (icon, spare) -> assertEquals(spare, OldPhoneIcons.shown(icon) { false }) }
        assertEquals("🔬 3 to test · About", OldPhoneIcons.shown("🧪 3 to test · About") { false })
        // Each by itself: a phone with Android 8.0 has the first and not the second.
        assertEquals("🧠 🔄", OldPhoneIcons.shown("🧠 🧩") { it == "🧠" })
    }

    @Test
    fun `the font is asked only for icons that have a spare`() {
        assertEquals("🎨 Themes", OldPhoneIcons.shown("🎨 Themes") { error("asked for $it") })
    }

    @Test
    fun `every spare is in Android 7's font`() =
        assertEquals(emptyList<String>(), OldPhoneIcons.SPARES.values.filter { newerThanAndroid7(it).isNotEmpty() })

    /** An icon newer than Android 7, in the app's code or texts, needs a spare in [OldPhoneIcons.SPARES]. */
    @Test
    fun `no icon is newer than Android 7 without a spare`() {
        val files = listOf("src/main", "src/full", "src/play").flatMap { File(it).walk().toList() }.filter { file ->
            val path = file.invariantSeparatorsPath
            if (file.extension == "xml") "/res/values" in path else file.extension == "kt" && path.substringAfterLast('/') !in WORDS
        }
        assertTrue("the sources are not there", files.size > 300)
        val found = files.flatMap { file ->
            file.readLines().filterNot { it.trimStart().startsWith("*") || it.trimStart().startsWith("/") }
                .flatMap { newerThanAndroid7(it.replace(ESCAPED) { m -> m.groupValues[1].toInt(16).toChar().toString() }) }
                .filterNot { it in OldPhoneIcons.SPARES }.map { "${file.name}: $it" }
        }
        assertEquals("give these a spare in OldPhoneIcons", emptyList<String>(), found)
    }

    @Test
    fun `the search knows a newer icon`() {
        assertEquals(listOf("🧪"), newerThanAndroid7("🎨 🧪 ⌨️ ok"))
        assertEquals(listOf("🪄"), newerThanAndroid7("🪄"))
    }

    private fun newerThanAndroid7(text: String): List<String> = text.codePoints().toArray()
        .filter { UCharacter.getType(it) == UCharacter.OTHER_SYMBOL.toInt() && UCharacter.getAge(it).major > ANDROID_7_UNICODE }
        .map { String(Character.toChars(it)) }

    private companion object {
        const val ANDROID_7_UNICODE = 9

        /** Not icons: the words a picture is drawn for, and the emoji the emoticons stand for. */
        val WORDS = setOf("DrawMe.kt", "Emoticons.kt")
        val ESCAPED = Regex("""\\u([0-9a-fA-F]{4})""")
    }
}
