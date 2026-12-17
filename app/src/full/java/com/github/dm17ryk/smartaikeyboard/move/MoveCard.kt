package com.github.dm17ryk.smartaikeyboard.move

import android.app.Activity
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.settings.PageContent
import com.github.dm17ryk.smartaikeyboard.settings.button
import com.github.dm17ryk.smartaikeyboard.settings.column
import com.github.dm17ryk.smartaikeyboard.settings.dp
import com.github.dm17ryk.smartaikeyboard.settings.note
import com.github.dm17ryk.smartaikeyboard.settings.outline
import com.github.dm17ryk.smartaikeyboard.settings.statusLine
import com.github.dm17ryk.smartaikeyboard.update.UpdateWork

/**
 * The bridge's card at the top of the home page (#456): the old id's last version says Typegrain moved
 * to its new name, what goes along and what Android will ask, and Move now. Its line under the button
 * follows the move ([AppMove.statusText]); it is redrawn whenever the move's work starts or ends, and
 * when Settings comes back to the screen, which is also when the backup is handed over.
 */
internal fun moveCard(activity: Activity): PageContent {
    val status = activity.statusLine("")
    val button = activity.button(activity.getString(R.string.move_button)) { AppMove.start(activity) }
    val card = activity.column {
        background = context.outline()
        setPadding(context.dp(16), context.dp(12), context.dp(16), context.dp(12))
        addView(TextView(context).apply {
            text = context.getString(R.string.move_title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        })
        addView(activity.note(activity.getString(R.string.move_text)))
        addView(button, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(status)
    }
    val box = activity.column {
        addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = context.dp(8)
            bottomMargin = context.dp(8)
        })
    }
    fun refresh() {
        val text = AppMove.statusText(activity)
        status.text = text.orEmpty()
        status.isVisible = text != null
        // Not while the new app may still be reading the last backup: a new start deletes it.
        button.isEnabled = UpdateWork.running == null && !AppMove.handOverPending(activity)
    }
    val watcher = {
        refresh()
        // Installed while Settings stayed on the screen: the backup goes over now.
        if ((activity as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true) {
            AppMove.handOverIfReady(activity)
        }
    }
    box.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            UpdateWork.watch(watcher)
            refresh()
        }

        override fun onViewDetachedFromWindow(v: View) = UpdateWork.unwatch(watcher)
    })
    refresh()
    return PageContent(box, onStart = ::refresh)
}
