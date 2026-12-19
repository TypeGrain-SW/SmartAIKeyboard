package com.github.dm17ryk.smartaikeyboard.ime

import android.content.Context
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.layout.KeyboardLoader

/**
 * A letter layout on the keyboard: the language it types ([id]), the sign on its key ([label], "En"),
 * its name and its layout file.
 */
data class KeyboardLanguage(
    val label: String,
    val name: String,
    val resId: Int,
    /**
     * The language's id ("en"; BCP 47, so later "pt-BR" and "sr-Latn"), as the dictionaries, the
     * learned words (files/userdict/<id>.txt) and the settings key it (#476): the layout file's `lang`,
     * never derived from the [label] when the file has one.
     */
    val id: String = label.lowercase(),
) {
    fun nameOrLabel(): String = name.ifBlank { label }

    companion object {
        /** Every letter layout in the app (res/xml/layout_*.xml), for the keyboard and the settings. */
        fun all(context: Context): List<KeyboardLanguage> = R.xml::class.java.fields
            .filter { it.name.startsWith("layout_") }
            .map { f ->
                val resId = f.getInt(null)
                val spec = KeyboardLoader.load(context, resId)
                val label = spec.label.ifBlank { f.name.takeLast(2).uppercase() }
                KeyboardLanguage(label = label, name = spec.name, resId = resId, id = spec.lang.ifBlank { label.lowercase() })
            }
    }
}
