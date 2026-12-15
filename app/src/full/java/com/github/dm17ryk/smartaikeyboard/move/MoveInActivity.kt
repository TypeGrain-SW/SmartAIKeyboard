package com.github.dm17ryk.smartaikeyboard.move

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.annotation.StringRes
import com.github.dm17ryk.smartaikeyboard.R
import java.util.concurrent.Executors

/**
 * Where the new app takes the bridge's backup (#456): no screen of its own. Started by the bridge for
 * a result, so [getCallingPackage] names the app that started it. Takes the backup only from the old
 * id signed with a pinned certificate, served by that app's own provider ([AppMove.checkSender]), and
 * only while this app never took one and has no words of its own ([AppMove.refusal]); restores it off
 * the main thread, then opens this app's Settings with Android's keyboard settings on top. Anything
 * else ends it at once, with nothing changed, and answers the bridge why: RESULT_OK only when taken.
 */
class MoveInActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Rebuilt by Android after its process was stopped: the hand-off is not there any more.
        if (savedInstanceState != null) {
            finish()
            return
        }
        val uri = intent.data
        val verdict = if (AppMove.role == MoveRole.NEW) AppMove.checkSender(this, callingPackage, uri) else SenderVerdict.WRONG_PACKAGE
        if (verdict != SenderVerdict.OK || uri == null) {
            Log.w(TAG, "hand-off refused: $verdict")
            answer(RESULT_CANCELED, R.string.move_in_failed)
            return
        }
        val app = applicationContext
        work.execute {
            val refusal = AppMove.refusal(app)
            val taken = if (refusal == null) runCatching { AppMove.takeOver(app, uri) } else null
            runOnUiThread {
                when {
                    refusal == TakeOverRefusal.ALREADY_MOVED -> answer(AppMove.RESULT_ALREADY_MOVED, R.string.move_in_already)
                    refusal == TakeOverRefusal.IN_USE -> answer(AppMove.RESULT_IN_USE, R.string.move_in_has_words)
                    taken?.isSuccess == true -> {
                        setResult(RESULT_OK)
                        AppMove.arrived(this)
                        finish()
                    }
                    else -> {
                        Log.w(TAG, "hand-off not taken", taken?.exceptionOrNull())
                        answer(RESULT_CANCELED, R.string.move_in_failed)
                    }
                }
            }
        }
    }

    /** Ends with [result] for the bridge and [message] for the user; nothing was changed. */
    private fun answer(result: Int, @StringRes message: Int) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_LONG).show()
        setResult(result)
        finish()
    }

    private companion object {
        const val TAG = "MoveIn"
        val work = Executors.newSingleThreadExecutor { r -> Thread(r, "move-in").apply { isDaemon = true } }
    }
}
