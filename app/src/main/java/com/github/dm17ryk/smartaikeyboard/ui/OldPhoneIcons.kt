package com.github.dm17ryk.smartaikeyboard.ui

import android.graphics.Paint
import java.util.concurrent.ConcurrentHashMap

/**
 * The app's emoji icons on a phone whose font is older than they are (#1254): Android 7 and 8 draw an empty box for
 * them. An older emoji takes the place of such an icon, and only there.
 *
 * An icon newer than Unicode 9 (Android 7's) needs its spare here; `OldPhoneIconsTest` finds those without.
 */
object OldPhoneIcons {

    /** The newer icons, each with one that Android 7 has. */
    val SPARES: Map<String, String> = mapOf(
        "🧠" to "🤖",
        "🧪" to "🔬",
        "🧩" to "🔄",
        "🧰" to "🛠️",
        "🧝" to "🏹",
    )

    /** What the phone's font said: it is asked once for each icon. */
    private val drawn = ConcurrentHashMap<String, Boolean>()

    /** [text], an icon or a line with icons in it, with the spares of those this phone cannot draw. */
    fun shown(text: String): String = shown(text) { icon -> drawn.getOrPut(icon) { Paint().hasGlyph(icon) } }

    internal fun shown(text: String, canDraw: (String) -> Boolean): String =
        SPARES.entries.fold(text) { line, (icon, spare) ->
            if (icon in line && !canDraw(icon)) line.replace(icon, spare) else line
        }
}
