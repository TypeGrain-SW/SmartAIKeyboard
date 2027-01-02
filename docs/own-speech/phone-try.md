# Trying own speech recognition on a phone

For #998. Only a debug build has it, and it is off until you choose it. How the engine was measured on a PC is in
[tools/own_speech/README.md](../../tools/own_speech/README.md).

## Before you start

1. A phone with an arm64 processor. GigaAM (Russian and English) needs about 4 GB of memory or more, the light models
   (Russian, Ukrainian and English; Hebrew) about 2 GB.
2. Install the debug build from the pull request's CI run (artifact `app-debug`). CI signs it with a key of its
   own, so sign it again with this PC's debug key first, the one the dev builds have. Then it goes over the dev build
   and keeps your settings and words (`-d`, because its version number is lower):

   ```
   & "$env:LOCALAPPDATA\Android\Sdk\build-tools\<version>\apksigner.bat" sign --ks "$env:USERPROFILE\.android\debug.keystore" --ks-pass pass:android app-debug.apk
   adb -s <serial> install -r -d app-debug.apk
   ```

   If `adb` says that the signatures differ, stop: uninstalling the app first would delete your settings and words.
   A phone with a GitHub token saved in the Debug settings puts the newest dev build back by itself when the
   keyboard hides. Remove the token there for the time of the try. Without one, this build does not update itself;
   install a dev build by hand afterwards.
   The light models need the library of `native/tinyasr`, which is in CI's builds only once it is published. Until
   then make the library and the app yourself:

   ```
   python native\tinyasr\build.py
   .\gradlew.bat :app:assembleDebug
   ```

   Gradle takes the library from `native/tinyasr/out`; only `build.py` needs Rust and the NDK. To build the app on
   another PC, take the two files in that folder along.

3. Copy the models (317 MB; `-Model tiny` 39 MB, `-Model tinyhebrew` 42 MB) from the PC. First only a check on the PC, then the copy:

   ```
   tools\own_speech\push_models.ps1 -Device <serial> -CheckOnly
   tools\own_speech\push_models.ps1 -Device <serial>
   ```

4. Settings > Debug > "Our own recognition (test)": choose **Russian and English** or **Russian and English, light**. The row must say "Files: all
   there and right" and "It can run on this phone". If not, it says why.
5. Voice typing itself must be on: the first tap on the microphone asks for it, as always.

After every try, open the row again ("Look again"): it has the numbers of the last time. With Debug mode on, they
are in the debug log too (`voice`, `own_run`). Neither has a word of what you said.

## What to say and what to look at

| # | Do | It should |
|---|---|---|
| 1 | Russian keyboard, microphone, one sentence, then wait | show the text about a second after you stop, with a capital and a full stop. This is also the first load of the model: write down how long |
| 2 | Three sentences with pauses, without touching the phone | write each one after its pause, none missing |
| 3 | Speak for a minute without a pause | write a piece about every 20 seconds; no word missing where it was cut |
| 4 | One sentence, and Stop on your last word | write all of it. The microphone's green dot goes at once |
| 5 | Start, say nothing | end by itself after about 5 seconds |
| 6 | Speak, and in the middle close the panel; again with Home; again by locking the phone | write nothing more, and the green dot goes **at once** |
| 7 | English keyboard: the same as 1 | write English |
| 8 | A few names from your own words, in Russian | spell them as you do |
| 9 | Whisper; then with music or a street behind you | say how much worse it gets |
| 10 | Speak a short "да" or "yes" alone | not lose it |
| 11 | Choose **Hebrew**, Hebrew keyboard, two sentences | show the words while you speak, and write each sentence after its pause, with punctuation |
| 12 | Start a voice recorder or a call, then the microphone in the keyboard | say that the microphone is busy, not hang |
| 13 | Take the microphone permission away in Android's settings, then tap the microphone | lead to the page that asks for it |
| 14 | Use another app for more than two minutes, then "Look again" | say that the model was let go, with less memory than before |
| 15 | Type right after dictating, and while the model loads | type as fast as always |
| 16 | Choose **Off** | use the phone's own recognizer again |

Do 1 to 10 with both choices for Russian and English: the light one should be faster and make a few more mistakes.

The light models show the words while you speak; they may still change until the pause. Look also at this:

| # | Do | It should |
|---|---|---|
| 17 | One long sentence | show the first words in the first two seconds or so, and go on without falling behind |
| 18 | Think for a second or two in the middle of a sentence | go on with the same sentence, or write the first half; lose nothing |
| 19 | Close the panel while words are shown | write nothing more |
| 20 | Speak for five minutes; on an old phone too | stay live, or go over to text after each pause by itself. The row then says "too slow for live text, so text after a pause" |

## What to write down

For each phone: its name, Android version and memory, and from the row: time to load, seconds of work per second of
speech, the longest wait, the time from Stop to the last text, memory before and after. Also whether the phone got
warm after five minutes of speech.

Live text takes much more work than text after a pause: 0.35 to 0.57 s per second of speech on a fast phone. When it takes
more than 0.9 s over two spans of 5 s of speech in a row, the phone is too slow for it: after the next pause the text comes
after each pause, with the same loaded model, and after half an hour live text is tried again. `tools/own_speech/phone_check.ps1`
measures it with recorded sentences.

Work per second must stay well below 1. If it is near 1, the text comes later and later, and after a minute of
waiting sound it ends with "the phone is too slow".

## After the try

`tools\own_speech\push_models.ps1 -Device <serial> -Remove` deletes the models from the app. Uninstalling the app
does it too.
