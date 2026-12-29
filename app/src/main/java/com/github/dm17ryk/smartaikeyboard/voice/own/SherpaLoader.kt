package com.github.dm17ryk.smartaikeyboard.voice.own

import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig

/**
 * The real models, by sherpa-onnx (#996). [library] says whether its native part is loaded: its classes are
 * touched only then. Its debug output stays off, as it would write to the phone's log.
 */
internal class SherpaLoader(private val library: () -> Boolean) : ModelLoader {
    override fun hasLibrary() = library()

    override fun load(model: OwnModel): LoadedModel = when (model.kind) {
        OwnModel.Kind.LIVE -> SherpaLiveModel(model)
        OwnModel.Kind.AFTER_PAUSE -> SherpaPauseModel(model)
    }

    companion object {
        /** More made nothing faster on the phones' few fast cores, and would slow the keyboard down. */
        const val THREADS = 2
    }
}

private class SherpaLiveModel(model: OwnModel) : LiveModel {
    private val pieces = model.pieces?.let { file -> file.useLines { HintWords.pieces(it) } }.orEmpty()

    private val recognizer = OnlineRecognizer(
        config = OnlineRecognizerConfig(
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(model.encoder.path, model.decoder.path, model.joiner.path),
                tokens = model.tokens.path,
                numThreads = SherpaLoader.THREADS,
                modelingUnit = if (model.pieces == null) "" else "bpe",
                bpeVocab = model.pieces?.path.orEmpty(),
            ),
            endpointConfig = EndpointConfig(
                rule3 = EndpointRule(false, 0f, LONGEST_SECONDS),
            ),
            decodingMethod = "modified_beam_search",
            maxActivePaths = 4,
            hotwordsScore = 2f,
        ),
    )

    override fun open(hints: Hints): LiveStream {
        val stream = recognizer.createStream(HintWords.usable(hints.words, pieces).joinToString("/"))
        return object : LiveStream {
            override fun accept(samples: FloatArray): String {
                stream.acceptWaveform(samples, SAMPLE_RATE)
                while (recognizer.isReady(stream)) recognizer.decode(stream)
                return recognizer.getResult(stream).text.trim()
            }

            override fun isPause() = recognizer.isEndpoint(stream)

            override fun next() = recognizer.reset(stream)

            override fun release() = stream.release()
        }
    }

    override fun release() = recognizer.release()

    private companion object {
        /** Speech without a pause is a piece after this time; a cut may fall into a word. */
        const val LONGEST_SECONDS = 60f
    }
}

private class SherpaPauseModel(model: OwnModel) : PauseModel {
    private val vad = Vad(
        config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = requireNotNull(model.detector).path, windowSize = SpeechDetector.WINDOW,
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

    override fun recognize(samples: FloatArray): String {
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
