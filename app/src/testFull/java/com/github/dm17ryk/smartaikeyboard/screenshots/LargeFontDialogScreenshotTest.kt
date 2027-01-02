package com.github.dm17ryk.smartaikeyboard.screenshots

import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/** The three dialogs that a 360x640 phone at a 200 % font cut the most (#1226). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@OptIn(ExperimentalRoborazziApi::class)
class LargeFontDialogScreenshotTest {

    private fun draw(name: String, language: String) = onSmallPhone(language, 2f) { activity ->
        DialogWords.ALL.first { it.name == name }.show(activity)
        captureScreenRoboImage("settings/dialogs_large_font/${name}_$language.png", screenshotOptions)
    }

    @Test
    fun `the typing stats asked again, in Russian`() = draw("stats_again", "ru")

    @Test
    fun `the backup's password with its fields and three answers, in Russian`() = onSmallPhone("ru", 2f) { activity ->
        AppDialog.BACKUP_PASSWORD.open(activity)
        captureScreenRoboImage("settings/dialogs_large_font/backup_password_ru.png", screenshotOptions)
    }

    @Test
    fun `the words asked again, in Hebrew`() = draw("words_again", "iw")
}
