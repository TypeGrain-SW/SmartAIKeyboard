package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import com.github.dm17ryk.smartaikeyboard.R
import com.github.dm17ryk.smartaikeyboard.update.ReleaseUpdates
import com.github.dm17ryk.smartaikeyboard.update.UpdatePrefs
import com.github.dm17ryk.smartaikeyboard.update.UpdateStatus
import com.github.dm17ryk.smartaikeyboard.update.UpdateWork
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CountDownLatch

/**
 * About's Updates after a rotation (#335, Codex on #340): Android rebuilds Settings while a check or
 * a download runs. The new section shows it running, then its result, without reopening the page.
 */
@RunWith(RobolectricTestRunner::class)
class UpdatesSectionRecreateTest {
    private val gate = CountDownLatch(1)

    @Before
    fun setUp() {
        ReleaseUpdates.enabledForTests = true
    }

    @After
    fun tearDown() {
        gate.countDown()
        UpdateWork.drain()
        ReleaseUpdates.enabledForTests = null
    }

    private fun activity(): Activity = Robolectric.buildActivity(Activity::class.java).setup().get().apply {
        setTheme(com.google.android.material.R.style.Theme_Material3_DayNight_NoActionBar)
    }

    /** The section on a fresh screen, attached as Settings attaches its page. */
    private fun shown(): Pair<Activity, UpdatesSection> {
        val activity = activity()
        val section = UpdatesSection(activity)
        activity.setContentView(section.view)
        idleMain()
        return activity to section
    }

    private fun idleMain() = shadowOf(Looper.getMainLooper()).idle()

    private fun texts(view: View): List<String> = when (view) {
        is ViewGroup -> (0 until view.childCount).flatMap { texts(view.getChildAt(it)) }
        is TextView -> listOf(view.text.toString())
        else -> emptyList()
    }

    private fun checkButton(section: UpdatesSection, label: String): Button =
        allViews(section.view).filterIsInstance<Button>().first { it.text.toString() == label }

    private fun allViews(view: View): List<View> =
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { allViews(view.getChildAt(it)) } else emptyList()

    @Test
    fun `a section rebuilt while a check runs shows it, then its result`() {
        val (old, _) = shown()
        val app = old.applicationContext
        // Started by the old screen; it ends after the rotation.
        UpdateWork.start(UpdateWork.Kind.CHECK) {
            gate.await()
            UpdatePrefs(app).status = UpdateStatus(UpdateStatus.Kind.CHECK_FAILED, 1L, "marker-9e1")
        }
        idleMain()
        old.finish()

        val (activity, section) = shown()
        val checking = activity.getString(R.string.updates_checking)
        val label = activity.getString(R.string.updates_check)
        assertTrue(texts(section.view).contains(checking))
        assertFalse(checkButton(section, label).isEnabled)

        gate.countDown()
        UpdateWork.drain()
        idleMain()
        assertFalse(texts(section.view).contains(checking))
        assertTrue(texts(section.view).any { it.contains("marker-9e1") })
        assertTrue(checkButton(section, label).isEnabled)
    }

    @Test
    fun `a section rebuilt while a download runs shows it`() {
        UpdateWork.start(UpdateWork.Kind.DOWNLOAD) { gate.await() }
        val (activity, section) = shown()
        assertTrue(texts(section.view).contains(activity.getString(R.string.updates_downloading)))
    }

    @Test
    fun `a section taken off the screen stops listening`() {
        val (activity, section) = shown()
        (section.view.parent as ViewGroup).removeView(section.view)
        val before = texts(section.view)
        UpdateWork.start(UpdateWork.Kind.CHECK) { gate.await() }
        idleMain()
        assertEquals(before, texts(section.view))
        assertFalse(texts(section.view).contains(activity.getString(R.string.updates_checking)))
    }
}
