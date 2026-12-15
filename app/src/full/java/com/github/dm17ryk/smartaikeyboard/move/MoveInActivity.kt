package com.github.dm17ryk.smartaikeyboard.move

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import com.github.dm17ryk.smartaikeyboard.R
import java.util.concurrent.Executors

/**
 * Where the new app takes the bridge's backup (#456): no screen of its own. Started by the bridge for
 * a result, so [getCallingPackage] names the app that started it. Takes the backup only from the old
 * id signed with a pinned certificate, served by that app's own provider ([AppMove.checkSender]);
 * restores it off the main thread, then opens this app's Settings with Android's keyboard settings
 * on top. Anything else ends it at once, with nothing changed.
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
            refuse()
            return
        }
        val app = applicationContext
        work.execute {
            val taken = runCatching { AppMove.takeOver(app, uri) }
            runOnUiThread {
                if (taken.isSuccess) {
                    setResult(RESULT_OK)
                    AppMove.arrived(this)
                    finish()
                } else {
                    Log.w(TAG, "hand-off not taken", taken.exceptionOrNull())
                    refuse()
                }
            }
        }
    }

    private fun refuse() {
        Toast.makeText(applicationContext, R.string.move_in_failed, Toast.LENGTH_LONG).show()
        setResult(RESULT_CANCELED)
        finish()
    }

    private companion object {
        const val TAG = "MoveIn"
        val work = Executors.newSingleThreadExecutor { r -> Thread(r, "move-in").apply { isDaemon = true } }
    }
}
