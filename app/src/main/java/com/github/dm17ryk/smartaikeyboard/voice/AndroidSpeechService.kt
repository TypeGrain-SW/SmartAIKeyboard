package com.github.dm17ryk.smartaikeyboard.voice

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.icu.util.ULocale
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.speech.ModelDownloadListener
import android.speech.RecognitionListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.annotation.RequiresApi

/**
 * [SpeechService] by Android's own `SpeechRecognizer` (#946), on the main thread as it demands. What the
 * phone offers depends on its Android version:
 * - before Android 12: the default service only; there is no on-device recognizer to ask for;
 * - Android 12: the on-device one too, but neither can be asked for its languages;
 * - Android 13 and later: both can be asked, and format their text (capitals and punctuation) if they can.
 *
 * Nothing here writes to a log: the audio stays with the recognizer, and the text goes to the listener only.
 */
class AndroidSpeechService(context: Context) : SpeechService {
    private val context = context.applicationContext
    private val main = Handler(Looper.getMainLooper())

    override fun available(source: SpeechSource): Boolean = when (source) {
        SpeechSource.ON_DEVICE -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && onDeviceAvailable()
        SpeechSource.DEFAULT -> SpeechRecognizer.isRecognitionAvailable(context)
    }

    // isOnDeviceRecognitionAvailable and createOnDeviceSpeechRecognizer are to be deprecated in favour of the
    // default service with EXTRA_PREFER_OFFLINE; that extra is a wish which a service may pass over, and
    // "Only on this phone" is a promise, so these stay.
    @Suppress("DEPRECATION")
    @RequiresApi(Build.VERSION_CODES.S)
    private fun onDeviceAvailable(): Boolean = SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    @Suppress("DEPRECATION")
    private fun create(source: SpeechSource): SpeechRecognizer? = try {
        when {
            !available(source) -> null
            source == SpeechSource.DEFAULT -> SpeechRecognizer.createSpeechRecognizer(context)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            else -> null
        }
    } catch (e: UnsupportedOperationException) {
        null // gone since it was asked for
    }

    override fun recognizer(source: SpeechSource, language: String): Recognizer {
        val app = ComponentName.unflattenFromString(serviceOf(source).orEmpty())?.packageName ?: return Recognizer.Phone()
        val label = try {
            val apps = context.packageManager
            apps.getApplicationLabel(apps.getApplicationInfo(app, 0)).toString().trim()
        } catch (e: PackageManager.NameNotFoundException) {
            ""
        }
        return Recognizer.Phone(app, label.ifEmpty { null })
    }

    /** The service behind [source], from where Android's SpeechRecognizer has it; there is no API for it, so null is a usual answer. */
    @SuppressLint("DiscouragedApi") // the name of the phone's on-device service is in no public resource
    private fun serviceOf(source: SpeechSource): String? = when (source) {
        SpeechSource.DEFAULT -> try {
            Settings.Secure.getString(context.contentResolver, DEFAULT_SERVICE)
        } catch (e: SecurityException) {
            null // an Android that no longer shows it to apps
        }
        SpeechSource.ON_DEVICE ->
            context.resources.getIdentifier(ON_DEVICE_SERVICE, "string", "android").takeIf { it != 0 }?.let(context::getString)
    }

    override fun askSupport(source: SpeechSource, language: String, answer: (SupportAnswer) -> Unit): (() -> Unit)? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val recognizer = create(source) ?: return null
        return ask(recognizer, language, answer)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun ask(recognizer: SpeechRecognizer, language: String, answer: (SupportAnswer) -> Unit): (() -> Unit)? {
        var open = true
        val callback = object : RecognitionSupportCallback {
            override fun onSupportResult(support: RecognitionSupport) {
                if (open) answer(SupportAnswer.Languages(support.toLanguages()))
            }

            override fun onError(error: Int) {
                if (open) answer(SupportAnswer.Failed(error))
            }
        }
        return try {
            recognizer.checkRecognitionSupport(intent(language), { main.post(it) }, callback)
            val release = {
                open = false
                recognizer.destroy()
            }
            release
        } catch (e: SecurityException) {
            recognizer.destroy()
            null
        }
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun RecognitionSupport.toLanguages() = SpeechLanguages(
        installed = installedOnDeviceLanguages.toList(),
        pending = pendingOnDeviceLanguages.toList(),
        downloadable = supportedOnDeviceLanguages.toList(),
        online = onlineLanguages.toList(),
    )

    override fun open(source: SpeechSource): SpeechRecognition? = create(source)?.let { Recognition(it) { create(source) } }

    override fun download(source: SpeechSource, language: String, report: (DownloadReport) -> Unit): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return false
        val recognizer = create(source) ?: return false
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val relay = DownloadRelay(recognizer, report)
                recognizer.triggerModelDownload(intent(language), { main.post(it) }, relay)
                // Kept to hear of the download; one that never ends must not keep it for good.
                main.postDelayed(relay::close, DOWNLOAD_WATCH_MS)
                return true
            }
            recognizer.triggerModelDownload(intent(language))
            // The wish is on its way to the service: letting go at once could overtake it.
            main.postDelayed({ recognizer.destroy() }, DOWNLOAD_HOLD_MS)
            true
        } catch (e: SecurityException) {
            recognizer.destroy()
            false
        }
    }

    /** Hands on how a download goes, and lets its [recognizer] go at the end. Only scheduled is not running: it may wait for a network. */
    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private class DownloadRelay(private val recognizer: SpeechRecognizer, private val report: (DownloadReport) -> Unit) : ModelDownloadListener {
        private var open = true

        /** Nothing has come yet at 0: Android may still be asking, or waiting. */
        override fun onProgress(completedPercent: Int) {
            if (completedPercent > 0) report(DownloadReport.RUNNING)
        }

        override fun onScheduled() = Unit
        override fun onSuccess() = end(DownloadReport.DONE)
        override fun onError(error: Int) = end(DownloadReport.FAILED)

        fun close() {
            if (open) recognizer.destroy()
            open = false
        }

        private fun end(how: DownloadReport) {
            close()
            report(how)
        }
    }

    /**
     * A recognizer of its own for each utterance, [again] after the [first]: Android's hands an answer still on its
     * way to the listener set last, so a late one of the utterance before would pass for the next one's.
     */
    private class Recognition(first: SpeechRecognizer, private val again: () -> SpeechRecognizer?) : SpeechRecognition {
        private var recognizer: SpeechRecognizer? = first
        private var used = false

        override fun start(language: String, listener: SpeechRecognition.Listener) {
            if (used) {
                close()
                recognizer = again()
            }
            used = true
            val recognizer = recognizer ?: return listener.onError(SpeechErrors.CLIENT) // gone meanwhile
            recognizer.setRecognitionListener(Relay(listener))
            try {
                recognizer.startListening(intent(language))
            } catch (e: SecurityException) {
                listener.onError(SpeechErrors.INSUFFICIENT_PERMISSIONS)
            }
        }

        override fun stop() {
            recognizer?.stopListening()
        }

        override fun cancel() {
            recognizer?.cancel()
        }

        override fun close() {
            recognizer?.destroy()
            recognizer = null
        }
    }

    /** Hands on what matters of an utterance; the audio ([onBufferReceived]) is not looked at. */
    internal class Relay(private val to: SpeechRecognition.Listener) : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = to.onReady()
        override fun onBeginningOfSpeech() = to.onSpeechBegan()
        override fun onRmsChanged(rmsdB: Float) = to.onLevel(rmsdB)
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
        override fun onPartialResults(partialResults: Bundle?) = to.onPartial(bestText(partialResults))
        override fun onResults(results: Bundle?) = to.onFinal(bestText(results))
        override fun onError(error: Int) = to.onError(error)
    }

    companion object {
        /** Settings.Secure.VOICE_RECOGNITION_SERVICE, which is hidden. */
        internal const val DEFAULT_SERVICE = "voice_recognition_service"
        private const val ON_DEVICE_SERVICE = "config_defaultOnDeviceSpeechRecognitionService"
        private const val DOWNLOAD_HOLD_MS = 10_000L
        private const val DOWNLOAD_WATCH_MS = 10 * 60_000L

        /** The first of [results] with a text in it, which is the likeliest one, formatted where the service can. */
        internal fun bestText(results: Bundle?): String =
            results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()

        /** The question to a recognizer: [language], text while the user speaks, and formatted text where there is such a wish. */
        internal fun intent(language: String): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                putExtra(RecognizerIntent.EXTRA_ENABLE_FORMATTING, RecognizerIntent.FORMATTING_OPTIMIZE_QUALITY)
                putExtra(RecognizerIntent.EXTRA_HIDE_PARTIAL_TRAILING_PUNCTUATION, true)
            }
        }

        /** The country a language is mostly meant for ("ru" -> "RU"), for [VoiceRoute.choose]; empty when not known. */
        fun regionOf(language: String): String = ULocale.addLikelySubtags(ULocale.forLanguageTag(language)).country
    }
}

/** [VoiceTimer] on the phone's main thread. */
class MainVoiceTimer : VoiceTimer {
    private val main = Handler(Looper.getMainLooper())

    override fun after(delayMs: Long, task: () -> Unit): () -> Unit {
        val run = Runnable(task)
        main.postDelayed(run, delayMs)
        return { main.removeCallbacks(run) }
    }

    override fun now(): Long = SystemClock.elapsedRealtime()
}
