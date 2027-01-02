package com.github.dm17ryk.smartaikeyboard.debug

import com.github.dm17ryk.smartaikeyboard.AppSources
import com.github.dm17ryk.smartaikeyboard.feedback.DumpScrubber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fields that [LogMask] leaves whole ([LogMask.APP_FIELDS]) can only ever hold what the app itself
 * chose (#662). A word, the suggestion strip, a file from a link the user pasted would put a digit or an
 * address into the log in clear, so this is a rule, not a list to read by eye: no field of it is a word
 * field of either scrubber, and the sources are scanned for where each is given a value.
 */
class LogMaskFieldsTest {

    @Test
    fun `no field left whole is a word field of the log or of the dump scrubber`() {
        val wordNames = DebugLog.WORD_FIELDS + DumpScrubber.WORD_FIELDS.values.flatMap { it.keys } + DumpScrubber.WORD_FIELDS.keys
        val shared = LogMask.APP_FIELDS.intersect(wordNames.toSet())
        assertTrue("a word field is left whole: $shared", shared.isEmpty())
    }

    /**
     * Each name below is given a value only in the files listed. A name in a new file (a new event that
     * uses it) fails this: check that the value there is chosen by the app, never typed, pasted or read
     * from the field or from a link, then list the file. Else use another name, which is masked.
     */
    @Test
    fun `each field left whole is used only where its value was checked to be the app's own`() {
        val names = LogMask.APP_FIELDS - setOf("e", "t")
        val used = names.associateWith { name ->
            val pair = Regex("\"" + Regex.escape(name) + "\"\\s+to\\s")
            AppSources.files().filter { it.name != "DumpScrubber.kt" && pair.containsMatchIn(it.readText()) }.map { it.name }.toSortedSet()
        }
        val unknown = names - EXPECTED.keys
        assertTrue("a field of APP_FIELDS has no list of files here: $unknown", unknown.isEmpty())
        EXPECTED.forEach { (name, files) ->
            assertEquals("where \"$name\" is used changed: check the new value is the app's own, then list it", files, used[name].orEmpty())
        }
    }

    private companion object {
        /** Checked on 2026-12-22: the values are the app's own names (a package, a language code, a catalog model, an enum). */
        val EXPECTED: Map<String, Set<String>> = mapOf(
            "app" to setOf("DebugLog.kt", "LlmKeyboardService.kt"), // the app's version; the package of the field's app
            "lang" to setOf("LlmKeyboardService.kt", "QuickFixController.kt", "TextCheckController.kt", "VoiceSession.kt"), // VoiceSession: the language tag asked for
            "mode" to setOf("LlmKeyboardService.kt", "PictureArtPanelController.kt"),
            "model" to setOf("DebugLog.kt", "FeedbackPayload.kt", "LlmTranslator.kt", "OwnSpeechReport.kt", "RelayPayload.kt", "StylePanelController.kt", "StyleRunner.kt"),
            "sha" to setOf("LlmTranslator.kt", "StylePanelController.kt", "StyleRunner.kt"),
            "quant" to setOf("LlmTranslator.kt", "StylePanelController.kt", "StyleRunner.kt"),
            "font" to setOf("FontDownloads.kt", "FontPreviews.kt", "LegendTypefaces.kt", "SkinGallery.kt"),
            "packs" to setOf("TranslatePacksSection.kt", "TranslatePanelController.kt"),
            "engine" to setOf("TranslatePanelController.kt", "VoiceSession.kt"),
            "recognizer" to setOf("VoiceSession.kt"), // "typegrain", or the package of the phone's speech app
            "rule" to setOf("TextCheckController.kt"),
            "rules" to setOf("TextCheckController.kt"),
            "tool" to setOf("DrawMeModel.kt", "LlmTranslator.kt", "QuickFixController.kt", "StyleRunner.kt"),
            "error" to setOf(
                "BackdropDrawable.kt", "BackdropPhoto.kt", "FontDownloads.kt", "FontPreviews.kt", "LegendTypefaces.kt",
                "LlmKeyboardService.kt", "PicturePickActivity.kt", "SkinCardPictures.kt", "TextCheckController.kt", "VoiceSession.kt",
            ), // exception class names; VoiceSession: a SpeechError
            "why" to setOf("AutocorrectSession.kt", "LlmClient.kt", "LlmKeyboardService.kt"),
            "what" to setOf("GithubLinks.kt", "LlmKeyboardService.kt", "MainThreadWatch.kt", "OwnSpeechReport.kt", "OwnSpeechTry.kt", "VoiceSession.kt"), // GithubLinks: a field of a GitHub issue form, no log event
            "action" to setOf("DownloadService.kt", "LlmKeyboardService.kt", "ModelDownloads.kt", "PictureArtPanelController.kt", "StylePanelController.kt"),
            "outcome" to setOf("DrawMeModel.kt", "LensController.kt", "LlmTranslator.kt", "QuickFixController.kt", "StyleRunner.kt", "TextCheckController.kt"),
            "finish" to setOf("DynamicKeyboardView.kt"),
            "thermal" to setOf("CrashState.kt", "DrawMeModel.kt", "LlmTranslator.kt", "SlowKeyReport.kt", "StyleRunner.kt"),
            "stop" to setOf("RelayLogs.kt"),
            "problem" to setOf("CatalogStore.kt"),
            "item" to setOf("LlmKeyboardService.kt"),
            "direction" to setOf("LlmKeyboardService.kt"),
        )
    }
}
