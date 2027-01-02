**English** · [Русский](install-guide.ru.md) · [עברית](install-guide.he.md)

# How to install Typegrain

Typegrain is an Android keyboard for every language. English, Russian and Hebrew are built in, and 37 more languages download in the app, each with its own dictionary. This page shows how to install it, turn it on, keep it up to date and tell the developer about a problem. You need Android 7.0 or newer.

Settings, the first steps and the feedback form are in the phone's language if it is English, Russian or Hebrew, and in English on other phones. The pages **What's new**, **Test guide** and **Debug** are always in English.

## 1. Download and install

1. On the phone, open the [Releases](https://github.com/TypeGrain-SW/SmartAIKeyboard/releases) page. Under the newest release, in **Assets**, tap `typegrain-<version>.apk`, for example `typegrain-0.2.0.apk`.
2. Optional: check the file. Next to the APK is `typegrain-<version>.apk.sha256sum` with the file's SHA-256 checksum. On a computer, put both files in one folder and run:
   - Linux: `sha256sum -c typegrain-0.2.0.apk.sha256sum`
   - macOS: `shasum -a 256 -c typegrain-0.2.0.apk.sha256sum`
   - Windows: `certutil -hashfile typegrain-0.2.0.apk SHA256`, then compare the result with the number in the `.sha256sum` file.

   If they differ, do not install the file. Download it again.
3. Open the downloaded file, from the browser's downloads or from the Files app.
4. Android may say that this app cannot install unknown apps. Tap **Settings**, turn on **Allow from this source**, go back and tap **Install**. Google Play Protect may also say it does not know the app; you can choose to install it anyway. The names differ a little between phones.

## 2. Turn it on and choose it

1. Open **Typegrain** from the app list. The first time, **Getting started** opens. Tap **Turn on Typegrain**.
2. In the list that opens, turn on **Typegrain**.
3. Android warns that a keyboard may be able to collect all the text you type, including passwords and card numbers. Android shows this warning for every keyboard you add. Tap **OK**.
4. Back in Typegrain, pick **Typegrain** in the list of keyboards. If the list does not open by itself, tap **Choose Typegrain**. In other apps, switch keyboards with the keyboard icon in the navigation bar.
5. Tap **Next** to go through the other pages. The last one has a **Try it here** field to try the keyboard.

If you left these pages, the app's home page has the buttons **Enable keyboard** and **Switch keyboard** for the same two steps, and a **Try typing here** field.

**What Typegrain does with your typing:** typing, autocorrect and learning run on the phone. There is no account. What you type is not sent anywhere unless you send feedback, or turn on Debug mode or Also send corrected words, and nothing is learned in password fields. The app goes online only for what you start or turn on yourself, such as a translation pack, the on-device AI model or a report, plus a daily update check in builds from GitHub. Details: [Privacy](../README.md#privacy) and the [Privacy Policy](legal/privacy-policy.md).

## 3. The first run: crash reports

The first time you open Typegrain, a few short pages help you set it up: the keyboard, the languages, how it looks and feels. The page **Help the keyboard get better** offers crash reports, anonymous typing stats and corrected words. Nothing is turned on until you say so.

- **I agree, I'm 16 or older** turns all three on. **Choose** lets you tick only some of them. A crash is then sent the next time the app or the keyboard starts.
- **Not now** leaves them off. If the keyboard crashes, Settings shows the card **Typegrain stopped unexpectedly** the next time it opens. **Report** sends that one crash (it asks once first), **Open on GitHub** posts it from your own GitHub account, and **Dismiss** deletes it.

A crash report holds the phone model, the Android version, the app version, the lines of code that failed and a small dump (memory, temperature, keyboard language). It never holds anything you typed. It needs no account: it goes through the developer's crash relay, which opens a public GitHub issue without the dump. The dump stays private in the relay's own storage, never in a repository, and is deleted once processed, within 30 days. The relay keeps no IP address.

**To change it later:** **Settings > Help & feedback**, section **Crash reports**:
- **Send crash reports automatically**: off by default.
- **Offer to report crashes**: shows the crash card after a crash. On by default.

The first steps can be opened again from **Settings > About**. **Help make Typegrain better**, on the Help & feedback page, says more about crash reports and feedback.

## 4. Updates

- **A newer version installs over the old one.** Download the new APK from [Releases](https://github.com/TypeGrain-SW/SmartAIKeyboard/releases), open it and tap **Update**. Do not uninstall first: your settings, learned words and downloaded models stay. Uninstalling deletes them.
- Your version is shown in **Settings > About**.
- **Updates from inside the app** ([#335](https://github.com/TypeGrain-SW/SmartAIKeyboard/issues/335)). Typegrain checks this project's latest release once a day, and in **Settings > About** when you tap **Check for updates**. When a new version is out, a notification and a card on the About page show it with its notes. **Download and install** downloads it, checks its checksum and installs it. Beta versions are offered only if you already have a beta, or if you turn on **Beta versions**.
- **Or with Obtainium** ([#457](https://github.com/TypeGrain-SW/SmartAIKeyboard/issues/457)). [Obtainium](https://github.com/ImranR98/Obtainium) installs Typegrain from this project's releases and keeps it up to date. Open `obtainium://add/https://github.com/TypeGrain-SW/SmartAIKeyboard` on the phone, or in Obtainium tap **Add app** and paste `https://github.com/TypeGrain-SW/SmartAIKeyboard`. Set the APK filter to `^typegrain-[0-9][0-9A-Za-z.-]*\.apk$`, and turn on **Include prereleases** only if you want betas. A Typegrain that Obtainium installed leaves updates to Obtainium: it makes no daily check of its own, and About says so.
- If Android says **App not installed**, the copy on the phone came from another build, such as a test build. Uninstall it first, then install the new one. This deletes your learned words.

## 5. Report a problem

**Write to the developer.** **Settings > Help & feedback > Report a bug**. The same page also has **Request a feature**, **Post an idea** and **Ask a question**.
- A form opens: write a title and what happened. A contact is optional, only if you want a reply.
- The switch **Add the build, phone model and Android version** is on for a bug. **Preview** shows exactly what will be sent.
- Tap **Send**. No GitHub account is needed, and the message goes privately to the developer. Without a connection, it is kept on the phone and sent later by itself.
- **Open on GitHub instead** posts it in public from your own GitHub account.

**Send logs.** Logs help with wrong corrections or keys that miss. The full log, with the words you type, is recorded only while Debug mode is on.
1. **Settings > Debug**: turn on **Debug mode**. A dialog says what is recorded: the keys you press and where you touched them, the suggestions and corrections, the app you type in, and the text of fields where the keyboard may learn. Password, e-mail and web address fields, incognito fields and private fields are never recorded. Tap **Turn on**.
2. Use the keyboard until the problem happens again.
3. Debug mode sends its logs by itself (see below). To send them at once, tap **Send logs now** on the Debug page; or tap **Share logs** and pick an app, such as e-mail or a chat, to send the file to the developer, and say what went wrong and when.
4. Turn **Debug mode** off when you are done. This deletes its logs not sent yet.

**Logs sent for you** ([#336](https://github.com/TypeGrain-SW/SmartAIKeyboard/issues/336)). Logs go once a day, on Wi-Fi or another unmetered network, through the same relay as crash reports, under a random install id, with no GitHub account or token.
- Turning Debug mode on is your consent to send its full log, words and text included.
- Without Debug mode, **Settings > Help & feedback**, section **Typing logs**, has two switches, both off by default: **Anonymous typing stats** (no words or text) and **Also send corrected words** (common dictionary words only).
- Turning a switch, or Debug mode, off deletes its logs not sent yet.
- Logs, a shared file included, are checked automatically by Typegrain's engine-debugging script. The developer does not read them. Only when the script finds a typing or correction mistake does an AI agent look at the log entries around that mistake, to find its cause. Logs are never shared, sold or used for advertising, and they are deleted after 30 days.

**Test builds** ([#338](https://github.com/TypeGrain-SW/SmartAIKeyboard/issues/338)). On a test build, Debug mode also installs each new test build by itself when the keyboard closes, from the same relay, with no GitHub account or token; **Check for update** on the Debug page looks at once. Test builds are signed with the developer's test key, so a test build and a released build cannot update each other: uninstall one before you install the other.

**Crashes** are covered in [section 3](#3-the-first-run-crash-reports).
