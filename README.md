<p align="center">
  <img src="docs/brand/social/typegrain-social-preview.png" width="100%" alt="Typegrain: autocorrect that learns on your phone">
</p>

**English** · [Русский](README.ru.md) · [עברית](README.he.md)

# Typegrain
> An Android keyboard that corrects and learns on the phone.

[![CI](https://github.com/TypeGrain-SW/SmartAIKeyboard/actions/workflows/ci.yml/badge.svg)](https://github.com/TypeGrain-SW/SmartAIKeyboard/actions/workflows/ci.yml)
![Platform](https://img.shields.io/badge/platform-Android%207%2B-brightgreen)
![Offline](https://img.shields.io/badge/typing-100%25%20offline-success)
[![License](https://img.shields.io/badge/license-PolyForm%20Noncommercial%201.0.0-blue)](LICENSE)

<p align="center">
  <img src="docs/images/keyboard-2.png" width="30%" alt="English with suggestions, light Paper theme">
  <img src="docs/images/keyboard-3.png" width="30%" alt="Russian, a typo fixed to Привет, RGB theme">
  <img src="docs/images/keyboard-1.png" width="30%" alt="Hebrew, dark Graphite theme">
</p>

Typegrain types in **40 languages**, each with its own dictionary and autocorrect. English, Russian and Hebrew are built in; the other 37 download from **Settings > Languages**. Languages that share letters mix without switching. **Voice typing** has its own recognition on the phone for English, Russian, Ukrainian and Hebrew.

Typing, autocorrect and learning all run **on the phone**. There is no account, and no cloud service of ours unless you send a crash report or feedback, or turn on the opt-in typing logs. What you type stays on the phone, unless you send feedback, or turn on Debug mode or **Also send corrected words**.
The app is free, and its source code is public under the [PolyForm Noncommercial License](LICENSE): free for personal and other noncommercial use, while commercial use needs a [license from the author](COMMERCIAL.md). It is headed for Google Play.

**[Install guide](docs/install-guide.md)** · **[Wiki](https://github.com/TypeGrain-SW/SmartAIKeyboard/wiki)** · **[First steps](https://github.com/TypeGrain-SW/SmartAIKeyboard/wiki/First-steps)** · **[Report a problem](#report-a-problem)** · **[Roadmap](https://github.com/TypeGrain-SW/SmartAIKeyboard/milestones)**

## Highlights

**Typing**
- Autocorrect with four levels: Off, Gentle, Normal and Strong. It looks at the words around the typo, puts back hyphens ("ктото" becomes "кто-то") and missed spaces, writes known abbreviations in their usual form (usa becomes USA) and gives names their capital letter (paris becomes Paris).
- Press **Delete** right after a correction to get back what you typed. That correction is not made again in the same field.
- Suggestions above the keys, including whole phrases, an emoji for the word you type, and suggestions for any word you tap into. Emoticons and emoji offer each other: `:)` gives 🙂.
- **Swipe the space bar** left or right to change the language. **Hold the space bar and slide** to move the cursor, sideways or up and down between lines.
- **Slide left on Delete** to select whole words, or up for whole sentences; they go on release. Holding Delete speeds up from letters to words to sentences. **Shift + Delete** deletes forward.
- **Undo** and **Redo** at the end of the toolbar, in every app.
- The comma and period keys beside the space bar can each be turned off. Long press can put the option you pick most first, and **Long-press time** sets how long to hold a key (150 to 800 ms).
- The keyboard opens in the language you last used in each app.
- Number, phone and date fields open a digit pad.
- Password, e-mail and web address fields are never corrected, and neither are e-mail addresses and links typed anywhere.

**Languages**
- To download, 1 to 4 MB each: Albanian, Armenian, Basque, Belarusian, Bosnian, Bulgarian, Catalan, Croatian, Czech, Danish, Dutch, Estonian, Finnish, French, Galician, Georgian, German, Greek, Hungarian, Icelandic, Irish, Italian, Latvian, Lithuanian, Macedonian, Norwegian Bokmål, Polish, Portuguese (Brazil, Portugal), Romanian, Serbian, Slovak, Slovenian, Spanish, Swedish, Turkish, Ukrainian and Welsh.
- Languages with the same letters share one page of keys, and each word is corrected in the language it belongs to. So English and Spanish, or Russian and Ukrainian, mix without switching. Touch and hold a key for the letters of all your languages.

**Voice typing**
- Tap the microphone above the keys; it is in the place of **Undo** while there is nothing to undo. At any time hold the comma key and choose the microphone, or tap **Voice typing** in the tools. What you say is written where the cursor is, with punctuation.
- Typegrain's own recognition works on the phone, without the internet. Its models download in **Settings > Voice typing**: Russian and English (163 MB), a smaller one for Russian, English and Ukrainian (35 MB), and Hebrew, still in beta (40 MB).
- Other languages use the phone's own speech recognition. It may send sound to its servers only if you allow online recognition.
- The microphone is on only while the voice panel says that it is listening. Typegrain does not keep the sound.

**Learning on the phone**
- Learns your words, the typos you make and where your finger lands on each key. A new word is learned only once it comes up again, never junk.
- The **Learned words** page shows every learned word and where it came from. Edit, keep, delete or restore a word, or add your own.
- Nothing is learned in password or private fields.
- An **Incognito** switch, in the tools panel or Settings > Typing: while it is on, nothing you type is learned or remembered in any field, and new copies stay out of the clipboard history.
- **Backup and restore** saves your settings and words to a file you keep, with an optional password, and brings them back on a new phone.

**Tools above the keys**
- A toolbar with your pinned tools and a grid button for all of them: Fix & style, Translate, Fix errors, Punctuation, Clipboard, Edit text, Next language, Emoji, Settings, One-handed, Modes, Incognito, Picture to art and Draw me. Drag the dots at its left end to resize the keyboard.
- **Translate:** pick From and To, or let Detect find the language. Translation runs on the phone with Google ML Kit language packs, or with the optional on-device AI model for other languages. Translations with the ML Kit packs are powered by [Google Translate](https://cloud.google.com/translate). For fun, To also offers Morse code, Braille, runes, upside-down text, ASCII-art banners and more.
- **Fix & style:** fix spelling and punctuation, rewrite the text in another tone (Formal, Casual, Literary, Gen Z and more) or a playful slang or verse, or give your own instruction. **Fix errors** and **Punctuation** also work in one tap from the toolbar.
- **On-device AI:** Gemma by default, or a model you pick from a catalogue of Hugging Face models or add as a GGUF file. It is optional and runs on the phone.
- **Picture to art:** turns a photo into Braille, classic or block text art.
- **Draw me:** type "draw me a cat" and get a picture made of text.
- **Clipboard history:** copied texts as cards. Tap to paste, pin the ones you want to keep. The last copied text also waits on the toolbar for a one-tap paste.
- **Emoji panel** with categories, recent emoji and skin tones.
- **Edit text** panel: arrows, Home, End, Select, Select all, Copy, Cut, Paste, Undo and Redo.
- **One-handed mode:** narrower keys at the left or right edge, chosen separately for the screen upright and sideways.

**Look and feel**
- More than 80 themes in 14 collections, each with a light and a dark side, in System, Light, Dark or AMOLED mode, plus Material You, which follows your wallpaper colors.
- A background behind the keys: wood, metal, leather, moods, or your own photo.
- Mechanical keycaps in 17 shapes, keyboard cases, 27 fonts for the letters, and sliders for keyboard height, key width, rounding and spacing. Letters grow with a taller keyboard, and **Large keys** gives big keys with big letters in one tap.
- Backlight, 14 lighting effects, reflections between keys and a color for the pressed key.
- Key sounds (Clicky, Thock, Typewriter and more) and vibration you can tune. The space bar can have its own vibration strength.

<p align="center">
  <img src="docs/images/long-press.png" width="23%" alt="The long-press grid with accented letters">
  <img src="docs/images/themes.png" width="23%" alt="The themes page with the live keyboard">
  <img src="docs/images/keys-look.png" width="23%" alt="Key shapes on the Keys and look page">
  <img src="docs/images/settings.png" width="23%" alt="The settings home page">
</p>

## Install
1. **Get the APK.** Download it from the [Releases](https://github.com/TypeGrain-SW/SmartAIKeyboard/releases) page, or use the link you were given. Open the file on the phone. If Android asks, allow your browser or file app to install unknown apps. The Google Play release is [planned](https://github.com/TypeGrain-SW/SmartAIKeyboard/milestones).
2. **Turn it on.** Open **Typegrain** from the app list. The first time, **Getting started** opens: tap **Turn on Typegrain**, and in the list that opens, switch on **Typegrain**. Android warns that a keyboard can collect what you type: it says this for every keyboard. See [Privacy](#privacy).
3. **Choose it.** Back in Typegrain, pick **Typegrain** in the list of keyboards. If the list does not open by itself, tap **Choose Typegrain**. The next pages set the languages, the look and the feel, and the last one has a field to try the keyboard. Later, **Enable keyboard** and **Switch keyboard** on the app's home page do the same two steps. In other apps, use the keyboard icon in the navigation bar to switch.

**Updates.** The APK from Releases looks for a new version there once a day, with no account, and offers it in **Settings > About**: one tap downloads it, checks its SHA-256 checksum and installs it. The Google Play build has no Debug mode and no self-update; Google Play updates it.

**Add to Obtainium.** [Obtainium](https://github.com/ImranR98/Obtainium) installs Typegrain from the Releases and keeps it up to date: open `obtainium://add/https://github.com/TypeGrain-SW/SmartAIKeyboard` on the phone, or in Obtainium tap **Add app** and paste `https://github.com/TypeGrain-SW/SmartAIKeyboard`. Each release has one phone APK, `typegrain-<version>.apk`; for the APK filter, use `^typegrain-[0-9][0-9A-Za-z.-]*\.apk$`. Turn on **Include prereleases** for betas. A Typegrain that Obtainium installed leaves its updates to Obtainium and does not look for them itself.

The menu names differ a little between phones. More help: [Install and enable](https://github.com/TypeGrain-SW/SmartAIKeyboard/wiki/Install-and-enable).

**Step by step**, with checking the download, the first run, updates and reporting a problem: the [install guide](docs/install-guide.md).

## First steps
- Type in the **Try typing here** field on the Typegrain home page.
- Make a typo and press space: it is fixed. Press **Delete** right away to get your word back.
- **Swipe the space bar** to change the language.
- **Hold a letter** for accents and symbols. Slide to the one you want and let go.
- Tap the **grid button** above the keys to see all tools. Touch and hold a tool to pin it to the bar or take it off.
- Pick a theme in **Settings > Themes**. The live keyboard under the page shows each change.

The wiki page [First steps](https://github.com/TypeGrain-SW/SmartAIKeyboard/wiki/First-steps) has more.

## Privacy
**In plain words:**
- Typing, autocorrect and learning work without the internet. What you type is not sent anywhere, unless you send feedback, or turn on Debug mode or **Also send corrected words** (both off by default).
- There is no account, no ads and no analytics of our own.
- What the keyboard learns stays in the app's private storage. **Settings > Dictionary & learning > Forget everything learned** erases it.
- Nothing is learned in password or private fields.
- The clipboard history stays on the phone. Copies marked as sensitive, such as passwords from a password manager, are never kept. Turning the history off erases it.
- Your learned words, clipboard history, background photo, crash reports and debug data are left out of Android's backup and phone-to-phone transfer. Your settings and recent emoji are backed up. (A backup made by an older build may still hold learned words until the next backup replaces it.) **Settings > Backup and restore** saves your settings and words to a file only when you tap **Save to a file**, where you choose; Typegrain uploads nothing.
- The app uses the internet only for what you start or turn on yourself, except the daily update check of release builds from GitHub, and Google ML Kit, which once Translate has started it may contact Google by itself. All of it is listed below.

**When the app uses the internet:**
- **Translate panel (Google ML Kit).** The translation runs on the phone. Each language needs a pack of about 30 MB from Google, downloaded only when you tap **Download**, by default on Wi-Fi only. **ML Kit does not start with the app: it starts only when you first open the Translate panel, or tap Download in Settings > On-device AI.** Until then it sends nothing and downloads nothing. (After that, it also starts when Settings > On-device AI lists the language packs.) ML Kit's [Terms & Privacy](https://developers.google.com/ml-kit/terms) say that input text is processed on the device and that "ML Kit does not send that data and the resultant outputs to Google servers".
  - Detect uses ML Kit's language identification, whose model is built into the app: nothing is downloaded for it.
  - Once it runs, ML Kit "may contact Google servers from time to time in order to receive things like bug fixes, updated models and hardware accelerator compatibility information", and sends Google "metrics about the performance and utilization of the APIs" (same page).
  - Google's [data disclosure page](https://developers.google.com/ml-kit/android-data-disclosure) lists what that covers for Translate and Language ID: the configured source and target languages and the identified languages; device information (manufacturer, model, OS version and build, ML hardware accelerators); and event types such as model downloads. Translate also uses Firebase remote config and Firebase installations for remote configuration diagnostics. Google says the data is encrypted in transit and not passed to third parties.
  - Google's pages do not say whether these metrics can be turned off once ML Kit runs. To keep Translate from starting ML Kit at all, do not open the panel.
- **On-device AI models.** Downloaded from Hugging Face (about 5 GB for the default) only when you tap **Download** in Settings > On-device AI > Change model. That page also fetches Hugging Face's list of public models, and a model's page asks for that model's details. Hugging Face sees the phone's IP address, as any website does; if you saved a Hugging Face token for gated models, it goes with these requests. Fix & style, Draw me and AI translations then run on the phone.
- **Fonts.** A font marked with a cloud in **Keys & look** is downloaded through Google Play services when you tap it. After that it is kept on the phone.
- **Help & feedback** and **Report on GitHub** open GitHub in your browser. A bug report is filled in with the build, the phone model and the Android version, never with what you typed. You post it from your own GitHub account.
- **Crash relay.** In builds that have one, **Report** on the crash card sends the crash to the developer's crash relay, once you agree to what it holds, and **Send crash reports automatically** (off by default) sends new crashes at the next start. It sends the phone, the app version, the code frames and a small dump, never what you typed, in any mode (in Debug mode the dump also holds debug events, with every word taken out first). The relay opens a public GitHub issue without the dump; the dump stays private in the relay's own storage, never in a repository, where it is processed automatically and deleted, at the latest 30 days after it arrives. The relay stores no IP address and deletes its records of reports after 90 days.
- **Updates.** A release build from GitHub asks this project's GitHub Releases page for a new version by itself, once a day when the keyboard closes; there is no switch for it. No account is used, but GitHub sees the phone's IP address and Android's standard user agent, which names the phone model and the Android version. It downloads one only when you tap **Download and install**. The Google Play build has no updater. When Obtainium installed the app, the app skips the check and sends nothing: Obtainium looks for updates itself.
- **Debug mode** is for testers, is off by default, and is not in the Google Play build. Turning it on is consent to send its full typing log once a day on Wi-Fi through the developer's crash relay: keys, where each key was touched and for how long, corrections and field text, never from password fields. Without Debug mode, **Help & feedback > Typing logs** has two opt-in switches, off by default: anonymous typing stats (no words or text) and, on top, the common words of corrections, undos and picked suggestions, with up to three words the keyboard considered (usually including the one it chose). Logs are checked automatically by Typegrain's engine-debugging script; the developer does not read them, and an AI agent looks only at the entries around a mistake the script found. They are deleted after 30 days. A tester's GitHub token is only for installing test builds: the check runs whenever a token is saved, even with Debug mode off, up to every 15 minutes when the keyboard closes; delete the token to stop it.

More detail: the wiki page [Privacy](https://github.com/TypeGrain-SW/SmartAIKeyboard/wiki/Privacy) and the [Privacy Policy](docs/legal/privacy-policy.md).

## Report a problem
- In the app: **Settings > Help & feedback > Report a bug**. In release builds (and the developer's test builds) it opens a form in the app. Write what happened and tap **Send**: it goes privately to the developer, with no GitHub account. A switch adds the build, the phone model and the Android version, and **Preview** shows exactly what is sent. **Open on GitHub instead** posts it in public from your own account. The same page has **Request a feature**, **Post an idea** and **Ask a question**.
- A build without the crash relay, such as one you build yourself or the APK from a CI run, opens GitHub's bug form instead, with the build and phone filled in. With Debug mode on, it first offers to attach the debug logs through the share sheet.
- Or open a [bug report](https://github.com/TypeGrain-SW/SmartAIKeyboard/issues/new/choose) yourself. Say what you did, what you expected and what happened. The build number is in **Settings > About**.
- If Typegrain stops unexpectedly, Settings offers the crash report the next time it opens. **Report** sends it to the developer without a GitHub account (it asks once first), **Open on GitHub** posts it from your own account, and **Dismiss** deletes it. The report holds the build, the phone model and the lines of code where it failed, never anything you typed. A build without the crash relay offers **Report on GitHub** only.
- Sending debug logs, step by step: the [install guide](docs/install-guide.md#5-report-a-problem).
- Ideas and questions are welcome in [Discussions](https://github.com/TypeGrain-SW/SmartAIKeyboard/discussions).

## For developers

**Build.** You need JDK 17 and the Android SDK (in `local.properties` or `ANDROID_HOME`) with platform 37 installed (`sdkmanager "platforms;android-37.0"`): the app compiles against Android 37 and targets 36 (#693):

```sh
./gradlew :app:testDebugUnitTest   # unit tests, including the autocorrection quality gates
./gradlew :app:assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

**Screenshot tests.** The keyboard and Settings are drawn on the JVM on phones and tablets, upright and turned, in split screen, light and dark, right to left and with a large font, and compared with golden images in `app/src/test/screenshots`. `./gradlew :app:verifyRoborazziDebug` compares, `./gradlew :app:recordRoborazziDebug` updates the images after a change to how a screen looks. How to record, review and add screens: [`docs/screenshot-tests.md`](docs/screenshot-tests.md).

**CI.** GitHub Actions ([`ci.yml`](.github/workflows/ci.yml)) runs the unit tests, builds the debug APK and compares the screenshots for every pull request and every push to `master`, and attaches the APK and test reports to the run (and the image differences when a screenshot changed). Dependabot keeps the actions and Gradle dependencies up to date.

**Releases.** Push a version tag to publish a signed APK on the [Releases](https://github.com/TypeGrain-SW/SmartAIKeyboard/releases) page ([`release.yml`](.github/workflows/release.yml)):

```sh
git tag v0.2.0 && git push origin v0.2.0      # v0.2.0-beta.1 makes a pre-release
```

The tag sets `versionName` (`0.2.0`) and `versionCode` (`major*10000 + minor*100 + patch`). Release notes start with a "How to install" line that links to the [install guide](docs/install-guide.md) and a line on Obtainium, followed by the merged pull requests. The release's one APK is `typegrain-<version>.apk`, in lower case, the only file that Obtainium's APK filter takes (#457). The bridge and the old id's releases have `Typegrain-<version>.apk`, and dev builds go to the separate debug repository; the listing entry for Obtainium's app list is in [docs/obtainium](docs/obtainium/README.md). Signing uses the repository secrets `SIGNING_KEYSTORE_FILE` (the `.jks`, base64-encoded), `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD`, which `tools/make_signing_key.ps1` makes and sets (#454). The same key signs the Play bundle and is the key Play App Signing holds, so a GitHub release and a Play install update each other. Keep a backup of the keystore outside GitHub, and a second copy offline: Android installs an update only if it is signed with the same key.

**Moving from the old app id (#456).** Before #454 the app was `com.github.dm17ryk.smartaikeyboard`, signed with the key in the `ANDROID_*` secrets. Its last release, the bridge, is this code built with `-PlegacyAppId`: run the **Bridge release** workflow ([`bridge-release.yml`](.github/workflows/bridge-release.yml)) by hand from master, once, with a version above every release. Old installs update to it and offer **Move now**, which installs the newest release of the new id and hands it the words and settings. Each side pins the other's certificate (`-PmoveToCerts`, `-PmoveFromCerts`: in CI the repository variables `MOVE_TO_CERTS` and `MOVE_FROM_CERTS`). New releases publish `<apk>.sha256sum`, so old installs never take them, only the bridge. For dev phones, run **Dev build** by hand with `bridge` checked, after a normal run has put a new-id build on the relay. The old key's secrets live in the environment `bridge` (master only), the new key's in `release` (`v*` tags only); the exact order of steps is in [the Play Console checklist](docs/play-listing/console-checklist.md#the-move-to-the-new-app-id-456-the-order-of-steps).

**Contributing.** Every change starts with an [issue](https://github.com/TypeGrain-SW/SmartAIKeyboard/issues/new/choose) that has labels and a milestone. Pull requests say `Closes #N`, pass CI and a code review, and are squash-merged. Details: [Building and contributing](https://github.com/TypeGrain-SW/SmartAIKeyboard/wiki/Contributing). A contribution is accepted only under a contributor license agreement ([CONTRIBUTING.md](CONTRIBUTING.md)). Ideas from other keyboards are welcome, but their code, assets and texts are not: everything here is written from scratch. [`docs/feature-inventory.md`](docs/feature-inventory.md) is the feature survey behind the roadmap.

**Legal.** [Privacy Policy](docs/legal/privacy-policy.md), [Terms of Use](docs/legal/terms-of-use.md), and the [Google Play Data safety answers](docs/legal/data-safety.md), built from the [data inventory](docs/legal/data-inventory.md) of every network call and every piece of stored data.

## License
The code is licensed under the [PolyForm Noncommercial License 1.0.0](LICENSE). The source is public, but it is not open source by the OSI definition: the license allows noncommercial use only.

- **Free:** any noncommercial purpose, such as personal study, research, experiments, hobby projects and private entertainment, and use by charities, educational institutions, public research, health and safety or environmental organizations and government institutions. Keep the license and its `Required Notice:` line with every copy you pass on.
- **Commercial use** (a product or service of a company, a Linux distribution or a device maker included) needs a separate license from the author. How to ask: [COMMERCIAL.md](COMMERCIAL.md).
- **Earlier versions:** versions published before this change remain available under the Apache License 2.0 to anyone who got them. The new license applies from this change on.
- **Contributions** are accepted under a contributor license agreement: see [CONTRIBUTING.md](CONTRIBUTING.md).

- **Data and libraries in the app** keep their own licenses, which are listed in [`NOTICE`](NOTICE) and shown in **Settings > Open source**:
  - word lists: CC BY-SA 4.0;
  - word pairs and proper nouns from Tatoeba: CC BY 2.0 FR;
  - emoji data: Unicode License;
  - FIGlet fonts: BSD-3-Clause;
  - libraries: Apache License 2.0, MIT (llama.cpp, ONNX Runtime) and Google's terms (ML Kit, Play services).

  The page is built from the `NOTICE` files in `app/src/main/assets` (one credit block per data set or
  library); a unit test fails when an asset file or a Gradle dependency has no credit.
- **The Typegrain name and logo** are not covered by the code license. A fork must use its own name and icon.
