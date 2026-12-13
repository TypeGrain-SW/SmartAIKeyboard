package com.github.dm17ryk.smartaikeyboard.update

/** The automatic update check runs at most once a day (#335); About's Check for updates runs at once. */
object UpdateThrottle {
    const val DAY_MS = 24L * 60 * 60 * 1000

    /** Whether a check is due at [now] after one at [lastCheck] (0: never). A clock set back makes one due. */
    fun due(now: Long, lastCheck: Long): Boolean = lastCheck <= 0L || now < lastCheck || now - lastCheck >= DAY_MS
}
