package com.github.dm17ryk.smartaikeyboard.debug

import android.content.res.Resources
import com.github.dm17ryk.smartaikeyboard.R

/**
 * What a run of Send logs now (or the daily send) did, in words for the Debug page (#368): each count
 * with its language's plural form ("Sent 1 log", "Sent 3 logs"; Russian and Hebrew forms too).
 */
object LogSendStatus {

    /** The line for a run that sent [LogRun.sent] of [total] finished files. */
    fun of(res: Resources, run: LogRun, total: Int): String {
        val some = res.getQuantityString(R.plurals.logs_sent_of, total, run.sent, total)
        return when (val stop = run.stoppedBy) {
            null -> if (run.turnedOff) res.getString(R.string.logs_send_turned_off, some) else all(res, run)
            is LogUploadResult.RateLimited -> res.getString(R.string.logs_send_limit, some)
            is LogUploadResult.Failed -> res.getString(R.string.logs_send_failed, some, stop.reason)
            else -> some
        }
    }

    /** Every file went: those sent, then those the relay would never take. */
    private fun all(res: Resources, run: LogRun): String {
        val sent = res.getQuantityString(R.plurals.logs_sent, run.sent, run.sent)
        val tooLarge = if (run.dropped > 0) res.getQuantityString(R.plurals.logs_sent_too_large, run.dropped, run.dropped) else ""
        return sent + tooLarge
    }
}
