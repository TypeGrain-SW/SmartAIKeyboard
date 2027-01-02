# Own speech recognition on a PC

To try it on a phone, see [docs/own-speech/phone-try.md](../../docs/own-speech/phone-try.md); `push_models.ps1`
copies the models into a debug build.

`OwnSpeechBench.kt` runs the very same classes as the app (`app/src/main/java/.../voice/own`) with the real
models on recorded sentences whose text is known, and counts the wrong words. It shows that the engine gives
what was measured for the models themselves (#53). It is not part of the app and no check runs it.

Needed, in folders outside the repository:

- a model with its files (see `OwnModel.gigaAm`, `OwnModel.tiny` and `OwnModel.tinyHebrew`); for GigaAM the
  speech detector `silero_vad.int8.onnx` from sherpa-onnx's release `asr-models`;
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
  gigaam <model's folder> <list> <results file> detector=<silero_vad.int8.onnx>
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

# Over the air

`air_check.ps1` (#1221) is the standing test of voice typing: one device plays recorded sentences, the other one listens
with the keyboard's voice panel in the try field of the app's settings. It taps the microphone, plays when the microphone
opened, waits for the listening to end, reads the field and counts the wrong words.

```
tools\own_speech\air_check.ps1 -Listener <serial> -Speaker <serial> -Language ru -Recognizer gigaam -Count 5 -Sentences <folder> -Out <folder>
```

- `-Recognizer gigaam`, `tiny` (the GigaAM folder is put aside for the run) or `phone` (the device's own recognizer).
- `-Case plain`, `long` (long recordings, with `-MaxSeconds`), `room` (nothing is played, nothing may be written), `pause` (3 s of silence in the middle), `again` (a
  second listening at once), `fresh` (the keyboard's process is new), `quiet`, `loud`.
- A further language needs only its recordings: `<folder>\<language>*.json`, a list of `{"f": <WAV file>, "raw": <its
  text>, "dur": <seconds>, "g": "FEMALE" or "MALE"}`. The keyboard must have the language.

Nothing is played from 21:00 to 09:00. Every run shows that the sound went through the microphone (`dumpsys audio`: who records, and whether it was silenced)
and how far the speech is above the room's noise at that microphone. Under about 15 dB a run says nothing about the
recognizer. It adds a line to `<Out>\results.tsv`, which is kept to compare a later model or build. The sentences are
kept in `<Out>` on this PC only; in the repository and in issues go numbers only.

The recordings used are from [FLEURS](https://huggingface.co/datasets/google/fleurs) (CC BY 4.0), each sentence brought
to -18 dBFS with peaks under -1. FLEURS says only whether a woman or a man spoke, not who: in Russian and English both
are there, in Hebrew only men. A second source with other speakers is still to be found.

`-StopAfter <s>` taps Stop that far into each recording. `-Res <folder>` gives the app's `res` folder when the build on the
listener has other texts than this checkout. The runs of 2027-01-01 are in `air_results.tsv` (numbers only).

Needed: a debug build on the listener with the models (`push_models.ps1`), our keyboard chosen, the microphone allowed
(the panel's page and Android's question), and for building the two small programs Java, the Android SDK and the Kotlin
compiler that Gradle has downloaded.

### Other keyboards

`-Keyboard gboard` or `samsung` runs the same playing, room measurement and counting with another keyboard of the
listening device (English, Russian, Hebrew). What the two need, set up by hand once:

- the three languages added in the keyboard, and its microphone question answered;
- Gboard sends the keyboard's language to Google's server. Samsung's keyboard, as it comes, opens Google voice typing,
  which has its own list of languages and listens for any of them: add all three there.

`-From <n>` takes the recordings in the list's order from the n-th on, so that rounds of several keyboards hear the same
ones in turn; `-Room <dB>` takes a room measured a moment ago; `-BuildDir` builds the two small programs once.
`-Case room -Room 0 -Volume 0` plays nothing: a silent try of the keys, the languages and the reading of the field.

The counting is in `air_count.ps1`, with its tests in `air_count_test.ps1`: letter case, punctuation, Hebrew points and
ё/е do not count, and a number written in digits equals the same number in words. The figures of `air_results.tsv` of
2027-01-01 were counted without the last rule.

## Long speech, loudness and noise, from files

`long_check.py make` joins short recordings into ones of 30, 60, 120 and 300 s (with pauses, and without), for
`OwnSpeechBench.kt` with the option `marks`; `long_check.py count` then counts the words lost, doubled and changed at
the places where the recording was cut. `noise_check.py` makes the same sentences at several levels, clipped, and under
noises at 20 to 0 dB, one list a condition for the same bench.

Cafe and street noise: `PCAFETER` and `STRAFFIC` (first channel) from
[DEMAND](https://zenodo.org/records/1227121) (CC BY 4.0). Nothing of the recordings is in the repository.

## Many voices and music

`voices.py fetch` takes one session each of many speakers of [VoxForge](http://www.voxforge.org) (GPL v3, no account):
English with its accents, Russian with its regions. `voices.py count` gives the wrong words by gender, age and accent.
No Hebrew set with women was found that needs no account and says its licence.

Music as a noise (`noise=music:<WAV>` of `noise_check.py`): Satie, Gymnopédie 2 played by Michael Laucke, and Bach, the
first prelude for cello, both public domain from Wikimedia Commons.
