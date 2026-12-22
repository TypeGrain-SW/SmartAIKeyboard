package com.github.dm17ryk.smartaikeyboard.ui

import android.content.Context
import android.view.View
import android.view.View.MeasureSpec
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Report at the end of an AI panel's status line (#676). */
@RunWith(RobolectricTestRunner::class)
class ResultAreaTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val status = TextView(context)
    private val area = ResultArea(context, View(context), status)
    private val report = descendants(area).single { it.contentDescription == context.getString(R.string.ai_report_action) }

    private fun lay() {
        area.measure(MeasureSpec.makeMeasureSpec(1000, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(600, MeasureSpec.EXACTLY))
        area.layout(0, 0, 1000, 600)
    }

    @Test
    fun `the status line ends before Report and takes the whole width without it`() {
        area.setReportable(true)
        lay()
        assertTrue("the status runs under Report", status.right - status.paddingRight <= report.left)
        assertEquals(status.bottom, report.bottom)
        val room = status.paddingRight
        area.setReportable(false)
        assertTrue(status.paddingRight < room)
    }

    /** Drawn text follows the measured size: a size measured outside a layout pass moved Report off its line. */
    @Test
    fun `a second result leaves Report as it was laid out`() {
        area.setReportable(true)
        lay()
        area.setReportable(true)
        assertEquals(report.height, report.measuredHeight)
        assertEquals(report.width, report.measuredWidth)
    }
}
