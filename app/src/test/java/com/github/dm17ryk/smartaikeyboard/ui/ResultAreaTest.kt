package com.github.dm17ryk.smartaikeyboard.ui

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.screenshots.descendants
import com.github.dm17ryk.smartaikeyboard.ui.theme.ThemeColors
import com.github.dm17ryk.smartaikeyboard.ui.theme.Themes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Report at the end of an AI panel's status line (#676). */
@RunWith(RobolectricTestRunner::class)
class ResultAreaTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val status = TextView(context)
    private val answer = ScrollView(context).apply { addView(View(context).apply { minimumHeight = 5000 }) }
    private val area = ResultArea(context, answer, status)
    private val report = descendants(area).single { it.contentDescription == context.getString(R.string.ai_report_action) }

    private fun lay() {
        area.measure(MeasureSpec.makeMeasureSpec(1000, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(600, MeasureSpec.EXACTLY))
        area.layout(0, 0, 1000, 600)
    }

    @Test
    fun `the status line ends before Report and takes the whole width without it`() {
        area.setReportable(true)
        lay()
        val report = this.report
        assertTrue("the status runs under Report", status.right - status.paddingRight <= report.left)
        assertEquals(status.bottom, report.bottom)
        val room = status.paddingRight
        area.setReportable(false)
        assertTrue(status.paddingRight < room)
    }

    @Test
    fun `Google's badge is whole on the status line, which ends before it (#917)`() {
        val badge = descendants(area).single { it.contentDescription == context.getString(R.string.translate_google_badge) } as ImageView
        assertEquals("shown before a translation", View.GONE, badge.visibility)
        area.setGoogle(true)
        lay()
        assertEquals(View.VISIBLE, badge.visibility)
        assertTrue("the status runs under the badge", status.right - status.paddingRight <= badge.left)
        assertEquals(status.bottom, badge.bottom)
        assertTrue("the badge is cut", badge.width >= badge.drawable.intrinsicWidth && badge.height >= badge.drawable.intrinsicHeight)
        val room = status.paddingRight
        area.setGoogle(false)
        assertEquals(View.GONE, badge.visibility)
        assertTrue(status.paddingRight < room)
    }

    @Test
    fun `the badge is white on dark decks, in color on light neutral ones and gray on light colored ones`() {
        fun on(hex: Long) = ResultArea.googleBadge(ThemeColors.rgb(hex))
        assertEquals(R.drawable.google_translate_white, on(0x000000))
        assertEquals(R.drawable.google_translate_white, on(0x263238))
        assertEquals(R.drawable.google_translate_color, on(0xFFFFFF))
        assertEquals(R.drawable.google_translate_color, on(0xECEFF1))
        assertEquals(R.drawable.google_translate_gray, on(0xF8BBD0))
        assertNotEquals(ResultArea.googleBadge(Themes.PAPER.deck), ResultArea.googleBadge(Themes.GRAPHITE.deck))
    }

    @Test
    fun `Report can be focused, so a D-pad and a switch reach it`() {
        assertTrue(report.isFocusable)
        assertTrue(report.isClickable)
    }

    /** One finger from ([x], [y]) up by [up] pixels, in steps, and off. */
    private fun drag(x: Float, y: Float, up: Float) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, dy: Float, at: Long) = MotionEvent.obtain(start, start + at, action, x, y - dy, 0).let { area.dispatchTouchEvent(it); it.recycle() }
        send(MotionEvent.ACTION_DOWN, 0f, 0)
        if (up > 0) for (i in 1..5) send(MotionEvent.ACTION_MOVE, up * i / 5, i * 16L)
        send(MotionEvent.ACTION_UP, up, 100)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `a tap on Report or just above it reports, a scroll that starts on the answer's last line scrolls`() {
        var reports = 0
        area.onReport = { reports++ }
        area.setReportable(true)
        // In a window: a click is posted, and runs only for an attached view.
        val window = Robolectric.buildActivity(Activity::class.java).setup().get()
        window.addContentView(area, FrameLayout.LayoutParams(1000, 600))
        shadowOf(Looper.getMainLooper()).idle()
        val x = (report.left + report.right) / 2f
        val lastLine = report.top + 3f
        assertTrue("the last line is not under Report's touch area", lastLine < status.top)
        drag(x, lastLine, up = 200f)
        assertEquals("the scroll reported", 0, reports)
        assertTrue("the answer did not scroll", answer.scrollY > 0)

        drag(x, lastLine, up = 0f)
        assertEquals(1, reports)
        drag(x, report.bottom - 3f, up = 0f)
        assertEquals(2, reports)
        // Not shown: the same places do nothing.
        area.setReportable(false)
        shadowOf(Looper.getMainLooper()).idle()
        drag(x, lastLine, up = 0f)
        assertEquals(2, reports)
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
