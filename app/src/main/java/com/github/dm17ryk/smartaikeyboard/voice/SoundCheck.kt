package com.github.dm17ryk.smartaikeyboard.voice

/**
 * Whether a recognizer got any sound while it listened (#1222), from what it tells of itself. Each has a loudness
 * scale of its own, and a silent room is not at its bottom, so the rise counts: [LOUD] reports that are [RISE_DB]
 * above the quietest one, which a single knock does not give. Some tell that speech began in a silent room too;
 * that is believed only when the loudness says nothing: none was told, or it never changed.
 */
internal class SoundCheck {
    private var quietest = Float.MAX_VALUE
    private var loudest = -Float.MAX_VALUE
    private val levels = mutableListOf<Float>()
    private var began = false
    private var loud = false

    fun level(db: Float) {
        if (loud || !db.isFinite()) return
        quietest = minOf(quietest, db)
        loudest = maxOf(loudest, db)
        // Only the loudest few matter: the quietest one may still come after them.
        levels += db
        levels.sortDescending()
        if (levels.size > LOUD) levels.removeAt(LOUD)
        loud = levels.size == LOUD && levels.last() - quietest >= RISE_DB
    }

    fun speechBegan() {
        began = true
    }

    val heard: Boolean get() = loud || began && loudest <= quietest

    companion object {
        const val RISE_DB = 6f
        const val LOUD = 3
    }
}
