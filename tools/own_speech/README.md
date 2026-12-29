# Own speech recognition on a PC

To try it on a phone, see [docs/own-speech/phone-try.md](../../docs/own-speech/phone-try.md); `push_models.ps1`
copies the models into a debug build.

`OwnSpeechBench.kt` runs the very same classes as the app (`app/src/main/java/.../voice/own`) with the real
models on recorded sentences whose text is known, and counts the wrong words. It shows that the engine gives
what was measured for the models themselves (#53). It is not part of the app and no check runs it.

Needed, in folders outside the repository:

- a model with its files (see `OwnModel.gigaAm` and `OwnModel.hebrew`); the speech detector
  `silero_vad.int8.onnx` from sherpa-onnx's release `asr-models`; for Hebrew the pieces of words with their
  scores (`piece<tab>score`), made from the model's `bpe.model`;
- `sherpa-onnx-native-lib-win-x64-2.0.4.jar` from sherpa-onnx's release v2.0.4, its two DLLs unpacked;
- `classes.jar` of the app's sherpa-onnx package (2.0.4), and `android.jar` of the SDK, as the classes name it;
- sentences as 16 kHz 16-bit mono WAV files, and a list of them: `file<tab>text` in each line. We used 150
  sentences a language of [FLEURS](https://huggingface.co/datasets/google/fleurs) (CC BY 4.0). Never use
  recordings of users.

Compile `voice/own/*.kt`, `voice/SpeechLibrary.kt` and `OwnSpeechBench.kt` with kotlinc, `classes.jar` and
`android.jar` on the class path. Then:

```
java -Djava.library.path=<folder of the DLLs> -cp <classes>;<kotlin-stdlib>;<classes.jar>;<android.jar>
  com.github.dm17ryk.smartaikeyboard.voice.own.OwnSpeechBenchKt
  gigaam <model's folder> <list> <results file> detector=<silero_vad.int8.onnx>
```

The options are in the comment at the top of the file: the user's words, a part of the list, several
sentences without a stop, quieter sound, and how soon it is ready after a cancel. Take care: it loads one
model of up to 460 MB.
