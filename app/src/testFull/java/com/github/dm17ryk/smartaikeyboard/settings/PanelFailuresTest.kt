package com.github.dm17ryk.smartaikeyboard.settings

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.Messenger
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.ime.DrawMeModel
import com.github.dm17ryk.smartaikeyboard.ime.StyleRunner
import com.github.dm17ryk.smartaikeyboard.llm.LlmClient
import com.github.dm17ryk.smartaikeyboard.llm.LlmFailure
import com.github.dm17ryk.smartaikeyboard.llm.LlmProtocol
import com.github.dm17ryk.smartaikeyboard.llm.LlmService
import com.github.dm17ryk.smartaikeyboard.llm.ModelRegistry
import com.github.dm17ryk.smartaikeyboard.llm.Style
import com.github.dm17ryk.smartaikeyboard.screenshots.idle
import com.github.dm17ryk.smartaikeyboard.translate.LlmTranslator
import com.github.dm17ryk.smartaikeyboard.translate.Translator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File

/**
 * A model that fails is told to the keyboard's AI panels in the phone's language (#883), without the
 * engine's own words: the Style panel and Quick fix (through [StyleRunner]), the Translate panel's AI
 * translator and Draw me.
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
class PanelFailuresTest(private val language: String, private val ownModel: Boolean) {

    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun `every panel words a failed model in the phone's language`() {
        SettingsTranslatedTextsTest.setLanguage(language)
        failingModelService()
        val shown = mutableMapOf<String, String>()
        choose()
        StyleRunner(app).start(Style.DEFAULT, null, "text", object : LlmClient.Listener {
            override fun onError(message: String) { shown["style"] = message }
        }, null)
        idle()
        choose()
        LlmTranslator(app).translate("en", "ru", "text", object : Translator.Listener {
            override fun onStatus(text: String) = Unit
            override fun onPiece(answer: String) = Unit
            override fun onDone(answer: String, note: String) = Unit
            override fun onError(message: String) { shown["translate"] = message }
        })
        idle()
        DrawMeModel(app).ask("rose", object : DrawMeModel.Listener {
            override fun onStatus(text: String) = Unit
            override fun onEmoji(emoji: String?) = Unit
            override fun onError(message: String) { shown["draw"] = message }
        })
        idle()
        assertEquals(setOf("style", "translate", "draw"), shown.keys)
        val own = if (language == "iw") HEBREW else CYRILLIC
        for ((panel, text) in shown) {
            assertTrue("$panel is not worded in $language: $text", own.containsMatchIn(text))
            assertFalse("$panel shows the engine's words: $text", DETAIL in text)
            assertFalse("$panel shows an English sentence: $text", ENGLISH.containsMatchIn(text))
        }
    }

    /** A model of the user's own is chosen again, so its failure brings the fallback notice. */
    private fun choose() {
        if (ownModel) ModelRegistry(app).choose(SettingsTranslatedTextsTest.addOwnModel(app).id)
    }

    /** The model process: every model fails to load in it, as LlmService says it. */
    private fun failingModelService() {
        val service = Messenger(Handler(Looper.getMainLooper()) { msg ->
            if (msg.what == LlmProtocol.GENERATE) {
                val failure = LlmFailure.notLoaded(DETAIL)
                msg.replyTo.send(Message.obtain(null, LlmProtocol.ERROR, msg.arg1, 0).apply {
                    data = Bundle().apply {
                        putString(LlmProtocol.KEY_TEXT, failure.english)
                        putString(LlmProtocol.KEY_REASON, failure.kind.code)
                        putString(LlmProtocol.KEY_DETAIL, failure.detail)
                        putBoolean(LlmProtocol.KEY_MODEL_FAILED, true)
                    }
                })
            }
            true
        })
        shadowOf(app).setComponentNameAndServiceForBindService(ComponentName(app, LlmService::class.java), service.binder)
    }

    companion object {
        private const val DETAIL = "No such device."
        private val CYRILLIC = Regex("\\p{IsCyrillic}")
        private val HEBREW = Regex("\\p{IsHebrew}")

        /** Two English words in a row; a model's or a product's name is one, or has a digit. */
        private val ENGLISH = Regex("\\b(The|model|did|could|not)\\b")

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0} own={1}")
        fun cases(): List<Array<Any>> = listOf("ru", "iw").flatMap { l -> listOf(false, true).map { arrayOf<Any>(l, it) } }
    }
}
