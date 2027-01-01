package com.github.dm17ryk.smartaikeyboard.voice.own

import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

/**
 * GigaAM, by sherpa-onnx (#996). [library] says whether its native part is loaded: its classes are
 * touched only then. Its debug output stays off, as it would write to the phone's log.
 */
internal class SherpaLoader(private val library: () -> Boolean) : ModelLoader {
    override fun hasLibrary(model: OwnModel) = library()

    override fun load(model: OwnModel): LoadedModel {
        check(model.kind == OwnModel.Kind.AFTER_PAUSE) { "no live text" }
        return SherpaPauseModel(model.parts as OwnModel.Parts.Sherpa)
    }

    companion object {
        /** More made nothing faster on the phones' few fast cores, and would slow the keyboard down. */
        const val THREADS = 2
    }
}

private class SherpaPauseModel(model: OwnModel.Parts.Sherpa) : PauseModel {
    private val vad = Vad(
        config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = model.detector.path, windowSize = SpeechDetector.WINDOW,
            ),
            sampleRate = SAMPLE_RATE,
            numThreads = 1,
        ),
    )

    private val recognizer = OfflineRecognizer(
        config = OfflineRecognizerConfig(
            modelConfig = OfflineModelConfig(
                transducer = OfflineTransducerModelConfig(model.encoder.path, model.decoder.path, model.joiner.path),
                tokens = model.tokens.path,
                numThreads = SherpaLoader.THREADS,
                modelType = "nemo_transducer",
            ),
        ),
    )

    override val detector = object : SpeechDetector {
        override fun speech(window: FloatArray) = vad.compute(window)

        override fun reset() = vad.reset()
    }

    /** It hears by itself which of its languages it is, and takes no words. */
    override fun recognize(samples: FloatArray, language: String, hints: Hints): String {
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(samples, SAMPLE_RATE)
            recognizer.decode(stream)
            return recognizer.getResult(stream).text
        } finally {
            stream.release()
        }
    }

    override fun release() {
        recognizer.release()
        vad.release()
    }
}
