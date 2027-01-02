# Own speech recognition on a PC

To try it on a phone, see [docs/own-speech/phone-try.md](../../docs/own-speech/phone-try.md); `push_models.ps1`
copies the models into a debug build.

`OwnSpeechBench.kt` runs the very same classes as the app (`app/src/main/java/.../voice/own`) with the real
models on recorded sentences whose text is known, and counts the wrong words. It shows that the engine gives
what was measured for the models themselves (#53). It is not part of the app and no check runs it.

Needed, in folders outside the repository:

- a model with its files (see `OwnModel.gigaAm`, `OwnModel.tiny` and `OwnModel.tinyHebrew`), and for all of them the
  speech detector `silero_vad.onnx` of [Silero VAD](https://github.com/snakers4/silero-vad) 6.3;
- for GigaAM `sherpa-onnx-native-lib-win-x64-2.0.4.jar` from sherpa-onnx's release v2.0.4, its two DLLs unpacked;
  for the light models `typegrain_tinyasr.dll`, which `python native/tinyasr/build.py --host` makes;
- `classes.jar` of the app's sherpa-onnx package (2.0.4), and `android.jar` of the SDK, as the classes name it;
- sentences as 16 kHz 16-bit mono WAV files, and a list of them: `file<tab>text` in each line. We used 150
  sentences a language of [FLEURS](https://huggingface.co/datasets/google/fleurs) (CC BY 4.0). Never use
  recordings of users.

Compile `voice/own/*.kt` (without `Microphone`, `OwnRecognition` and `OwnVoice`), `voice/SpeechLibrary.kt` and `OwnSpeechBench.kt` with kotlinc, `classes.jar` and
`android.jar` on the class path. Then:

```
java -Djava.library.path=<folder of the DLLs> -cp <classes>;<kotlin-stdlib>;<classes.jar>;<android.jar>
  com.github.dm17ryk.smartaikeyboard.voice.own.OwnSpeechBenchKt
  gigaam <model's folder> <list> <results file> detector=<silero_vad.onnx>
```

For the light models: `tiny <folder> <list> <results file> language=ru` and `tinyhebrew ... language=he`. On the 150
sentences they made 5.3 % wrong words in Russian, 5.6 % in Ukrainian (151 of 2,693; і and ї count as different letters) and
16.7 % in Hebrew. With 64 words of the user, half of them names in
the sentences and half not, 34 instead of 29 of 34 names were right in Russian and 25 instead of 17 of 32 in Hebrew,
and none was put in wrongly. The library takes the first 64 words.

These numbers are for text after a pause (the option `pause`). With live text, as the app has it, the final text is about
as good: on 36 sentences 5.7 % wrong words in Russian (6.2 % with `pause`) and 17.0 % in Hebrew (16.4 %). It is not the same in every run, as the library looks at the newest sentence again when the clock lets it.
Several runs at once slow each other down, and may be too slow for live text; then the rest comes after a pause, as on a
slow phone.

The options are in the comment at the top of the file: the user's words, a part of the list, several
sentences without a stop, quieter sound, and how soon it is ready after a cancel. Take care: it loads one
model of up to 460 MB.

# The light models on a device

`phone_check.ps1` runs recorded sentences through a debug build that is installed on a device: its own classes, library
and models, with the sound as fast as a microphone gives it, but without the microphone. It needs the models on the
device (`push_models.ps1`) and a folder of sentences outside the repository, whose names begin with `ru`, `en`, `uk` or `he`:

```
tools\own_speech\phone_check.ps1 -Device <serial> -Sentences <folder>
```

For each sentence it looks whether live words come before the end of the sound, whether text after a pause comes as
well, and whether nothing comes after a cancel. It prints the texts, the work per second of speech, when the first words
came, how soon the last text was there, and the memory; then `ALL WELL`, or `BAD` with what was wrong. Three sentences a
language take about two minutes. A device too slow for live words says so; that is not an error. Compile it from the
sources the app was built from. `-BuildOnly` needs no device.
