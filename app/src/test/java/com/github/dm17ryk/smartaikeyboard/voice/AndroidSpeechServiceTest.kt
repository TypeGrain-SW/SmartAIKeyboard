package com.github.dm17ryk.smartaikeyboard.voice

import android.app.Application
import android.content.ComponentName
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import com.github.dm17ryk.smartaikeyboard.MergedManifest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSpeechRecognizer

/** [AndroidSpeechService] against Robolectric's recognizer (#946), by Android version. */
@RunWith(RobolectricTestRunner::class)
class AndroidSpeechServiceTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val service = AndroidSpeechService(app)
    private val phone: ShadowSpeechRecognizer get() = shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer())

    /** Robolectric's phone has an on-device recognizer unless told otherwise. */
    @Before
    fun noRecognizer() = ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(false)

    private fun installDefault() {
        val name = ComponentName("com.example.speech", "com.example.speech.Service")
        shadowOf(app.packageManager).addServiceIfNotPresent(name)
        shadowOf(app.packageManager).addIntentFilterForService(name, IntentFilter(RecognitionService.SERVICE_INTERFACE))
    }

    private fun texts(vararg texts: String) = Bundle().apply {
        putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(*texts))
    }

    private class Heard : SpeechRecognition.Listener {
        val told = mutableListOf<String>()
        override fun onReady() { told += "ready" }
        override fun onLevel(db: Float) { told += "level $db" }
        override fun onSpeechBegan() { told += "began" }
        override fun onPartial(text: String) { told += "partial $text" }
        override fun onFinal(text: String) { told += "final $text" }
        override fun onError(code: Int) { told += "error $code" }
    }

    @Test
    fun `the manifest asks to see the speech recognizers, as Android 11 and later need`() {
        assertTrue(RecognitionService.SERVICE_INTERFACE in MergedManifest.queriedActions())
    }

    @Test
    fun `a phone with no recognizer`() {
        for (source in SpeechSource.entries) {
            assertFalse(service.available(source))
            assertNull(service.open(source))
            assertNull(service.askSupport(source, "en-US") {})
        }
    }

    @Test
    @Config(sdk = [30])
    fun `before Android 12 there is no on-device recognizer`() {
        installDefault()
        assertFalse(service.available(SpeechSource.ON_DEVICE))
        assertNull(service.open(SpeechSource.ON_DEVICE))
        assertTrue(service.available(SpeechSource.DEFAULT))
        assertNull(service.askSupport(SpeechSource.DEFAULT, "en-US") {})
    }

    @Test
    fun `the on-device recognizer is no way to the default one`() {
        installDefault()
        assertNull(service.open(SpeechSource.ON_DEVICE))
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        assertNotNull(service.open(SpeechSource.ON_DEVICE))
    }

    @Test
    fun `the languages, an error before them`() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        val answers = mutableListOf<SupportAnswer>()
        val release = service.askSupport(SpeechSource.ON_DEVICE, "en-US") { answers += it }
        ShadowLooper.idleMainLooper()
        phone.triggerSupportError(SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT)
        phone.triggerSupportResult(
            RecognitionSupport.Builder().addInstalledOnDeviceLanguage("en-US").addPendingOnDeviceLanguage("de-DE")
                .addSupportedOnDeviceLanguage("fr-FR").addOnlineLanguage("he-IL").build(),
        )
        ShadowLooper.idleMainLooper()
        assertEquals(
            listOf(
                SupportAnswer.Failed(SpeechErrors.CANNOT_CHECK_SUPPORT),
                SupportAnswer.Languages(SpeechLanguages(listOf("en-US"), listOf("de-DE"), listOf("fr-FR"), listOf("he-IL"))),
            ),
            answers,
        )
        release!!()
        assertTrue(phone.isDestroyed)
    }

    @Test
    fun `an utterance, its text the likeliest one`() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        val heard = Heard()
        val recognition = service.open(SpeechSource.ON_DEVICE)!!
        recognition.start("ru-RU", heard)
        ShadowLooper.idleMainLooper()
        phone.triggerOnReadyForSpeech(Bundle())
        phone.triggerOnRmsChanged(4f)
        phone.triggerOnPartialResults(texts("привет"))
        phone.triggerOnPartialResults(Bundle())
        phone.triggerOnResults(texts("", " Привет, мир. ", "привет мир"))
        phone.triggerOnError(SpeechRecognizer.ERROR_NO_MATCH)
        assertEquals(listOf("ready", "level 4.0", "partial привет", "partial ", "final Привет, мир.", "error 7"), heard.told)

        val asked = phone.lastRecognizerIntent
        assertEquals("ru-RU", asked.getStringExtra(RecognizerIntent.EXTRA_LANGUAGE))
        assertTrue(asked.getBooleanExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false))
        assertEquals(RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY, asked.getStringExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING))
        recognition.close()
        assertTrue(phone.isDestroyed)
    }

    /** Robolectric's recognizer cannot say it. */
    @Test
    fun `the begin of speech is handed on`() {
        val heard = Heard()
        AndroidSpeechService.Relay(heard).onBeginningOfSpeech()
        assertEquals(listOf("began"), heard.told)
    }

    @Test
    fun `a late answer stays with its own utterance`() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        val recognition = service.open(SpeechSource.ON_DEVICE)!!
        val first = Heard()
        recognition.start("en-US", first)
        ShadowLooper.idleMainLooper()
        val before = phone
        val second = Heard()
        recognition.start("en-US", second)
        ShadowLooper.idleMainLooper()
        assertTrue("the first utterance's recognizer is let go", before.isDestroyed)
        before.triggerOnResults(texts("late"))
        phone.triggerOnResults(texts("new"))
        assertEquals(listOf("final late"), first.told)
        assertEquals(listOf("final new"), second.told)
        recognition.close()
        assertTrue(phone.isDestroyed)
    }

    @Test
    fun `a recognizer that is gone at the next utterance is an error, not silence`() {
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true)
        val recognition = service.open(SpeechSource.ON_DEVICE)!!
        recognition.start("en-US", Heard())
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(false)
        val next = Heard()
        recognition.start("en-US", next)
        assertEquals(listOf("error ${SpeechErrors.CLIENT}"), next.told)
        recognition.close()
    }

    @Test
    fun `the numbers of the errors are Android's`() {
        assertEquals(
            listOf(
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_AUDIO,
                SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_CLIENT, SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS,
                SpeechRecognizer.ERROR_TOO_MANY_REQUESTS, SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE,
                SpeechRecognizer.ERROR_CANNOT_CHECK_SUPPORT,
            ),
            listOf(
                SpeechErrors.NETWORK_TIMEOUT, SpeechErrors.NETWORK, SpeechErrors.AUDIO, SpeechErrors.SERVER, SpeechErrors.CLIENT,
                SpeechErrors.SPEECH_TIMEOUT, SpeechErrors.NO_MATCH, SpeechErrors.RECOGNIZER_BUSY, SpeechErrors.INSUFFICIENT_PERMISSIONS,
                SpeechErrors.TOO_MANY_REQUESTS, SpeechErrors.SERVER_DISCONNECTED, SpeechErrors.LANGUAGE_NOT_SUPPORTED,
                SpeechErrors.LANGUAGE_UNAVAILABLE, SpeechErrors.CANNOT_CHECK_SUPPORT,
            ),
        )
    }

    @Test
    fun `the usual country of a language`() {
        assertEquals(listOf("US", "RU", "IL"), listOf("en", "ru", "he").map(AndroidSpeechService::regionOf))
    }

    @Test
    fun `the default service is named as Android names its app`() {
        fun chosen(service: String?) = Settings.Secure.putString(app.contentResolver, AndroidSpeechService.DEFAULT_SERVICE, service)
        assertEquals(Recognizer.Phone(), service.recognizer(SpeechSource.DEFAULT, "ru-RU"))
        chosen("com.example.speech/.Service")
        assertEquals("not seen by us", Recognizer.Phone("com.example.speech"), service.recognizer(SpeechSource.DEFAULT, "ru-RU"))
        shadowOf(app.packageManager).installPackage(
            PackageInfo().apply {
                packageName = "com.example.speech"
                applicationInfo = ApplicationInfo().apply { packageName = "com.example.speech"; name = "Speech"; nonLocalizedLabel = "Speech" }
            },
        )
        assertEquals(Recognizer.Phone("com.example.speech", "Speech"), service.recognizer(SpeechSource.DEFAULT, "ru-RU"))
        for (broken in listOf("", "no component")) {
            chosen(broken)
            assertEquals(Recognizer.Phone(), service.recognizer(SpeechSource.DEFAULT, "ru-RU"))
        }
    }

    @Test
    fun `an on-device recognizer that Android does not name is no error`() {
        val who = service.recognizer(SpeechSource.ON_DEVICE, "ru-RU") as Recognizer.Phone
        assertEquals(null, who.label)
    }
}
