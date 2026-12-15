package com.github.dm17ryk.smartaikeyboard.debug

import android.content.Context
import java.util.UUID

/** Where [InstallId] keeps its value: a prefs file on the phone, a variable in tests. */
interface IdSlot {
    fun get(): String?
    fun set(value: String)
}

/**
 * A random id for this install of the app, used only by Debug mode (#231): uploaded logs and crash
 * reports go to a folder named after it, so testers' logs stay apart without naming their phone.
 * Made the first time Debug mode is turned on, never sooner; "New install id" on the Debug page
 * replaces it. It says nothing about the phone or its owner, and it is kept out of backups, so a
 * restored or new phone gets its own.
 */
class InstallId(private val slot: IdSlot, private val newId: () -> String = { UUID.randomUUID().toString() }) {

    /** The id, or null when Debug mode was never turned on (or the stored value is damaged). */
    fun current(): String? = slot.get()?.takeIf { isValid(it) }

    /** The id, made now if there is none yet. */
    fun getOrCreate(): String = synchronized(LOCK) { current() ?: newId().also(slot::set) }

    /** Replaces the id with a new one and returns it; null, and nothing made, when there is none yet. */
    fun renew(): String? = synchronized(LOCK) { current()?.let { newId().also(slot::set) } }

    companion object {
        /** Shared-preferences file; excluded from backup (backup_rules.xml, data_extraction_rules.xml). */
        const val FILE = "install_id"
        const val KEY = "id"
        private val LOCK = Any()
        private val SHAPE = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")

        /** Whether [value] looks like an id made here (a lowercase UUID). */
        fun isValid(value: String): Boolean = SHAPE.matches(value)

        /** The install id kept in this app's [FILE] prefs. */
        fun of(context: Context): InstallId {
            val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            return InstallId(object : IdSlot {
                override fun get(): String? = prefs.getString(KEY, null)
                override fun set(value: String) = prefs.edit().putString(KEY, value).apply()
            })
        }
    }
}
