# Typegrain Privacy Policy

**Version 1.3 · 2 January 2027**

## Typegrain in one paragraph

Typegrain is a keyboard for Android. It is made for typing in any language; English, Russian and Hebrew are the first languages with full dictionaries, and more are coming. It corrects, suggests and learns on your phone. It is free, and its source code is public: anyone can read the code at <https://github.com/TypeGrain-SW/SmartAIKeyboard>.

This policy covers the Typegrain app as published on Google Play by **TypeGrain**, the developer named on the Google Play listing ("we"; contact: privacy@typegrain-sw.com), and our website [typegrain-sw.com](#our-website-typegrain-swcom). **The Google Play version has no Debug mode.** This policy describes the Google Play version, except for one section near the end, [Test builds with Debug mode](#test-builds-with-debug-mode). Test builds that the developer gives to testers outside Google Play can include Debug mode, which records typing and can send it to the developer. That section describes it.

## The short version

- **What you type stays on your phone.** The keyboard does not send your typing, your words or your messages to us or to anyone else. The one exception is a message you write to us yourself in the app's **feedback form**, with the text of an AI result if you add it, and send after seeing a preview (see [Sending feedback to us](#6-sending-feedback-to-us-the-feedback-form)). Separately, you can choose to send **typing logs** to help the keyboard improve: off by default, and with no words at all unless you also turn on corrected words (see [Typing logs](#typing-logs)).
- We have **no accounts**, **no ads** and **no analytics of our own**. What we run on a server is small: [our website](#our-website-typegrain-swcom) with its sign-up form, the file storage that language packs and speech models come from, and a **crash relay**. The relay gets a crash report only when you send one, or after you turn on automatic crash reports (see [Sending a crash report to us](#5-sending-a-crash-report-to-us-the-crash-relay)), a feedback message only when you send one, and typing logs only after you turn them on. We never sell data.
- What the keyboard learns from your typing is saved only on your phone, is left out of Android's backups, and can be erased with one button. It leaves the phone only in a backup file you save yourself, where you choose (see [Backups](#backups)).
- **Voice typing** (from version 0.3.0) works on your phone: with your phone's own speech recognition or, from version 0.3.0, with Typegrain's own. Only if you allow online recognition, after a warning, may the speech service of your phone send your voice to its servers (see [Online speech recognition](#9-online-speech-recognition-only-if-you-allow-it)).
- The app goes online only to **download things you ask for**: the AI model, translation packs, fonts and, from the versions that have them, language packs for the keyboard and speech models. One library, Google ML Kit, also sends Google technical usage data once you have opened Translate or downloaded a translation pack in Settings. After that, opening Settings > On-device AI starts it too. Details are below.

A keyboard sees everything you type, including passwords and private messages. You are right to ask what it does with them. This policy answers that.

## What happens to what you type

- Autocorrect, suggestions and learning run on your phone. The text goes nowhere, unless you turn on **Also send corrected words** or Debug mode (see [Typing logs](#typing-logs)).
- In **password fields** and in fields that ask for privacy (for example a browser's incognito mode), the keyboard does not learn and does not store anything.
- In **password fields** the AI features are switched off: the text of such a field never goes to the on-device AI. In a field that only asks for privacy, the AI features work when you tap them, as anywhere else; they run on your phone, and nothing is learned or kept from that field.
- The **on-device AI** (styles and AI translation) runs on your phone. Text you give it stays in the phone's memory while it works and is not saved.
- **Translate with Google ML Kit** also translates on your phone. Google says ML Kit does not send the text or the translation to Google.
- The **feedback form** (Settings > Help & feedback) is the only place where text you write is sent on purpose; apart from it, only the opt-in **Also send corrected words**, or Debug mode in a build from outside Google Play (a test build or an APK from GitHub Releases), sends words you typed (see [Typing logs](#typing-logs)). The form sends only the message you write there, and the text of an AI result if you switch that on, only when you tap **Send** after the preview. The keyboard does not learn from the form's fields, and Debug mode does not record them.
- **Voice typing** (from version 0.3.0) writes down what you say. The microphone is on only after you tap it, and only while the voice panel is open and says that it is listening. With your phone's speech recognition, which is another app or a part of Android, that app listens and gives the keyboard the text; Typegrain never holds the audio. With Typegrain's own recognition, which you can choose instead from version 0.3.0, Typegrain records your voice, turns it into text on the phone only, and holds the audio only in memory while it does so. Either way Typegrain writes the text only into the field you are in, keeps no copy of the audio or the text, and learns nothing from it. If this phone does not have your language yet, the panel can ask the phone's speech recognition to download it, when you tap **Download**. Voice typing is not there in password fields.
- **Lens mode can speak** (Settings > Keys & look > Size > **Speak the key in focus**, off by default). The key under your finger is then said aloud by the text-to-speech engine that is set in Android, which is another app on your phone. It gets the name of each key you reach, one at a time, so it can tell what you type while this is on. Typegrain uses only a voice that is installed on the phone and needs no network. Nothing is said in password fields or in fields that ask for privacy.

## What is kept on your phone

All of this is kept in the app's private storage on your phone. Other apps cannot read it. We cannot read it either. Uninstalling the app deletes all of it, and so does **Clear storage** in Android's settings for the app.

| What | Why | How to delete it |
|---|---|---|
| **Words and short phrases you use, and your own typos**, which words you write with a capital letter (names), how you tap the keys, the long-press options you pick most, and how strong autocorrect should be for you | Better corrections and suggestions | Settings > Dictionary & learning: remove a word, or **Forget everything learned**. You can also turn learning off there. A word you delete stays on the **Removed** list, on your phone, so that it is not learned again, until you take it off that list. A copy of the data set aside as damaged is kept at most 7 days, and a copy of an older version's text files at most 14 days. |
| **My typing** (from the version that has it): counts of how your presses hit each letter key (where you touch, which neighbour you meant, lost and doubled presses, typing tempo), with no word, order of keys, time of day or app name | To show you your own numbers in Settings > Dictionary & learning > **My typing** | **Delete these numbers** on that page, or **Forget everything learned**. They stay on your phone: they are sent to nobody, and are not in Android's backup or in your backup file. |
| **Words you never want suggested** | So the keyboard stops offering them | Settings > Dictionary & learning > **Never suggest**: remove a word. **Forget everything learned** leaves this list as it is. |
| **Instructions you typed in Fix & style** (the recent ones) | So you can use them again | Delete one from the list of recent instructions, or clear the app's storage. |
| **Your last choices in Picture to art**, for each app you used it in (the app's name and the choices; the picture you pick comes through Android's photo picker, is held in memory only and is not saved) | So the tool opens as you left it | Uninstall the app or clear its storage. |
| **Which features of the app you have used, and how often** (never what you typed) | For the tips and the test guide in Settings | Uninstall the app or clear its storage. |
| **The language you last used in each app** (the app's name and a language code) | So the keyboard opens in the right language | Uninstall the app or clear its storage. |
| **Clipboard history** (**on by default**): texts and pictures you copy, with the time | So you can paste them again from the Clipboard tool | Unpinned copies are deleted automatically after 1 hour (you can choose 15 minutes or 6 hours), and at most 30 of them are kept. Pinned copies stay until you remove them. Delete or Clear in the Clipboard panel. Turning **Keep a clipboard history** off erases everything. Copies marked as sensitive (for example by a password manager), copies made while a password field is open, very long texts and pictures over 10 MB are never kept. A picture you pasted into another app, or copied again, can stay up to 15 minutes after its card is gone, so that the app can still read it. |
| **Marks about your newest copy**, for the preview above the keys: when it was copied, its length and how often you pasted it, never the text. On Android 8 and newer they are kept even for a copy marked as sensitive and with the history off. | So the preview shows each copy once | A new copy replaces them. Uninstall the app or clear its storage. |
| **Undo history of the field you are typing in**: up to 10,000 characters on each side of the cursor, in memory only, never in a password field | So Undo and Redo can bring your text back | It is not saved, and goes when the app's process ends. |
| **Your background photo**, if you choose one | Your keyboard background | **Remove photo** in the backgrounds gallery. The app keeps a smaller copy without the photo's details, such as where it was taken. It never sees your other photos. |
| **Your own key sounds**, if you make some: short sounds cut from a recording you make, or from a sound or video file you pick (of a video, only the sound is read, never the picture) | So your keys play them | **Delete** on the pack in Settings > Sound & vibration > My sounds. The recording itself is never saved: only the cut sounds are kept, on your phone. |
| **Crash reports**: what went wrong in the app's code, the app version, and your phone's maker, model and Android version. Never what you typed. Each one also keeps a small dump: free memory, the phone's temperature level, how long the app and the phone had been running, the keyboard language, the last tool used, and whether Debug mode and incognito were on. Only in Debug mode does the dump also hold the last debug events and the app's own log lines (see [Test builds with Debug mode](#test-builds-with-debug-mode)). | So you can report a crash if you want to | Dismiss it on the crash card. Only the last 3 are kept. (In a test build with Debug mode on, see [Test builds with Debug mode](#test-builds-with-debug-mode).) |
| **Feedback messages waiting to be sent**: a message from the feedback form that could not go yet (no connection, or the daily limit reached), exactly as its preview showed it; at most 10 | So it goes later by itself instead of being lost | It is deleted once it is sent, or 30 days after you first tapped **Send** if it could not go by then; the form then says that a message was deleted, without showing it. The form lists the waiting messages, each with **Delete**. |
| **The feedback form's random id**: a random number made the first time you preview a message | The relay's limit on messages per phone per day | Uninstall the app or clear its storage. |
| **Downloaded files**: the AI models, translation packs, fonts, the list of models from Hugging Face and, from the versions that have them, language packs and speech models | So these features work offline | Settings > On-device AI: delete each model (Models or Downloads) and each translation pack. The list of models is replaced each time it is fetched again. **Remove** deletes a language pack on its language's page in Settings > Languages, and a speech model in Settings > Voice typing. Both also go when you clear the app's storage or uninstall the app. |
| **Your Hugging Face token**, only if you save one | To download models whose maker asks you to accept their terms | Downloads > **Delete the token**. It is kept encrypted and never backed up. |
| **Settings** and recent emoji | Your choices | Change them in Settings. |

<a id="backups"></a>**Backups.** If you turned on Android backup to your Google account, Android may back up your Typegrain **settings, recent emoji and which features you have used** there. Your learned words, Never suggest words, typed instructions, per-app languages and Picture to art choices, clipboard history, photo, own key sounds, crash reports, waiting feedback messages, the feedback form's id and downloads are **never** included. Google stores that backup for you, and we cannot see it.

**A backup file of your own.** Settings > Backup and restore saves your settings, recent emoji, saved words, Never suggest words and what the keyboard learned from your typing to one file, only when you tap **Save to a file**. You choose where it goes with Android's file picker: your phone, a memory card or a cloud folder. Typegrain uploads nothing and cannot see the file; if you save it to a cloud folder, that service keeps it under its own terms. You can protect the file with a password (it is then encrypted with AES-256); without a password, anyone who opens the file can read your words, and the app says so before saving. The file **never** holds your clipboard history, background photo, own key sounds, per-app languages, instructions typed in Fix & style, downloaded models, tokens, Debug mode or its logs, crash reports, feedback messages, or anything that identifies your phone. Restoring a file replaces your current settings and words after you confirm, and changes nothing if any part of the file is wrong. Delete the file where you saved it; uninstalling the app does not delete it.

## When the app uses the internet

The keyboard works without the internet. It goes online only in the cases below.

### 1. Downloading the on-device AI model (only when you tap Download)

- **What:** the Gemma 4 E4B language model, about 4.8 GB.
- **From whom:** Hugging Face (`huggingface.co`), a public site that hosts AI models.
- **What is sent:** an ordinary download request. Like any website, Hugging Face can see your IP address and the time. Nothing you type is sent. If you saved your own Hugging Face token for gated models, it is sent with the model list, model details and download requests to Hugging Face.
- **When:** only when you tap **Download** in Settings > On-device AI. Android shows the download in a notification.

#### Other models from Hugging Face

- **The list of models.** Settings > On-device AI > Models (opened with **Change model**) shows public models from Hugging Face (`huggingface.co`). The app asks Hugging Face for that list when you open the page and the list saved on your phone is more than a day old, or when you tap Refresh. Opening a model's page asks for its files. These requests name only the kind of models wanted, or the model you opened. No text you typed and no settings are sent. If you saved a Hugging Face token for gated models, it goes with these requests to huggingface.co. Like any website, Hugging Face can see your IP address and the time. Offline, the app shows the list it saved and says so.
- **Downloading a model.** Only when you tap **Download** (or paste a download link under Add your own). The file comes from Hugging Face or from the site of your link, over an encrypted (https) connection. A notification shows the download; by default it waits for Wi-Fi, unless you turn on **Use mobile data** on the Downloads page. Before a downloaded model is listed, the app checks it on your phone; nothing about it is sent.
- **Your Hugging Face token (optional).** Some models need you to accept their maker's terms on Hugging Face. For those you can save a Hugging Face token on the Downloads page. It is kept encrypted on your phone, never shown again or written to any log, and sent only to `huggingface.co`, never to another site. **Delete the token** removes it.

### 2. Google ML Kit for Translate

- **Language packs (only when you tap Download).** Each translation language needs a pack of about 30 MB from Google. The app downloads one only when you tap **Download**, in the Translate panel or next to that language in Settings > On-device AI. By default it waits for Wi-Fi.
- **When ML Kit starts.** ML Kit is a Google library inside the app. It does not start when the app starts. It starts in three places:
  - the **Translate panel**, when you open it;
  - **Download** next to a language in Settings > On-device AI, when you tap it;
  - **Settings > On-device AI**, when you open it, because that page shows which translation packs are on the phone. This page starts ML Kit only if ML Kit ran before (Translate opened, or a pack downloaded). That includes ML Kit run on another phone, if you restored Typegrain's settings from an Android backup of that phone.
- **Technical data that ML Kit sends to Google.** Once ML Kit has started, it can send Google technical usage data, for example:
  - device information: maker, model, Android version, and the chip used for machine learning;
  - app information: the app's name and version;
  - an identifier for this installation of the app, which is not meant to identify you or your phone;
  - performance and error data, such as how long a translation took or which error occurred;
  - the languages you translate between and the languages it detected.
- **What is not sent:** the text you translate and the translation. Google says that ML Kit processes them on the device.
- **Who decides how this data is used:** Google. Google says it uses the data to measure, debug, maintain and improve ML Kit and to detect misuse, that it sends the data over an encrypted connection, and that it does not pass it to third parties. See [ML Kit Terms & Privacy](https://developers.google.com/ml-kit/terms) and [ML Kit data disclosure](https://developers.google.com/ml-kit/android-data-disclosure). Google's own [Privacy Policy](https://policies.google.com/privacy) applies to it.
- **How to avoid it:** do not open the Translate panel. Until you do, ML Kit does not start, and Settings > On-device AI does not start it either (unless your settings were restored from a phone where Translate was used). Once Translate has been opened, Settings > On-device AI also starts ML Kit, so avoiding the panel is no longer enough. The app has no switch to stop these metrics. Clearing the app's storage, or uninstalling it, resets this: ML Kit then stays off until you open Translate again.

### 3. Fonts for the keys (only when you pick one, or a skin that uses one)

When you pick a key font that is not on your phone yet, or a skin whose letters use one, the app asks **Google Play services** on your phone for it. Google Play services downloads the font from Google Fonts. Only the font's name and weight are asked for. The app keeps a copy so the keyboard works offline. Google's [Privacy Policy](https://policies.google.com/privacy) covers Google Play services.

### 4. Reporting a crash on GitHub (only when you choose to)

If the app crashed, Settings can show a crash card with the report. For GitHub's form, the app makes no network request itself. (Two exceptions: the crash relay in section 5, and Debug mode in a build from outside Google Play (a test build or an APK from GitHub Releases), which can share crash reports with its logs; see [Test builds with Debug mode](#test-builds-with-debug-mode).) If you tap **Report on GitHub** (called **Open on GitHub** in builds with the crash relay), the app gives the report to your web browser, inside a link to a new issue on the project's GitHub page. Two things happen at two different moments:

- **Opening the page sends the report to GitHub.** The report text is part of the web address that your browser loads, so GitHub receives it as soon as the page opens, even if you then close the page without posting. We do not receive it at that point.
- **Posting makes it public.** Only when you submit the issue from your own GitHub account does the report appear on the project's public issue list, where we and everyone else can read it.

The crash card says this before you tap. **Report** opens the page in your web browser, not in another app that opens github.com links, so the form comes up filled in. It also copies the report (without the dump) to your phone's clipboard, in case the form still comes up empty. **Copy** copies the report with its dump, under a clear heading, without opening GitHub, so you can read the dump before you share it. Tapping **Report** does not delete the report from your phone: the card stays until you tap **Dismiss**.

The report holds what went wrong in the app's code, the app version, and your phone's maker, model and Android version. It never holds what you typed. The dump kept with it (see the table above) is never put in the web address, so **Report** never sends it to GitHub. GitHub's [Privacy Statement](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement) covers what GitHub receives.

### 5. Sending a crash report to us: the crash relay

So that you can report a crash without a GitHub account, the app can send it to our **crash relay**, a small service we run on Cloudflare. The relay files the crash as an issue on the project's GitHub page for you.

- **When:** only after you agree. The first time you tap **Report** on the crash card, the app shows what a report holds and what it never holds, and sends nothing until you tap **Send**. After that, **Report** sends at once. **Send crash reports automatically** in Settings > Help & feedback is **off** by default; it can be turned on only after the [age check](#age-check), and turning it on asks the same question first. When you set up the app for the first time, the page **Help the keyboard get better** offers it too (see [Typing logs](#typing-logs)). With it on, each new crash is sent once, the next time the app or the keyboard starts, on any network. It works even with **Offer to report crashes** off: crashes are then kept on the phone only until they are sent. The app never sends from a process that is crashing. Freezes ("not responding") are never sent to the relay: they stay on the card for GitHub's form.
- **What is sent:** the kind of crash (in the app's code or in the on-device AI engine), when it happened, the app version, your phone's maker, model and Android version, which part of the app stopped, and the stack: class and method names and line numbers, never error messages. With it goes the dump described in the table above (memory, temperature, how long the app and the phone had been running, the keyboard language, the last tool used, whether Debug mode and incognito were on). Only if Debug mode was on in a test build does the dump also hold the last debug events and the app's own log lines, and only with every word taken out first: an event keeps its name, its time, numbers, yes/no values and short names chosen by the app (such as the keyboard language), and a pressed key is kept only as its kind (letter, digit, space, delete, Shift, Enter or symbol), never as the key itself. Log lines are kept only when the app's own code wrote them, and of an error only its class and code lines, never its message. While Debug mode is on, the report also carries its random install id. Outside Debug mode, no identifier goes with the report.
- **What is never sent:** what you type, in any mode: no words, no letters you pressed, no text of a field. Nor your contacts, accounts or files.
- **What happens to it:**
  - The relay stores the report in a database at Cloudflare (D1) and **deletes it after 90 days**. It also keeps, for each kind of crash, a count, when it was first and last seen, and the app versions that had it.
  - The first report of a crash opens a **public issue** on GitHub with the stack, the app version and the phone (maker, model, Android version). This means those three are **shared publicly**: anyone can read the issue. The issue never holds the dump or the install id, and it holds nothing that identifies you. A crash seen again in a new app version adds a comment with that version. The issue stays on GitHub.
  - The **dump** never goes to GitHub or to any other repository. The relay keeps it **privately in its own storage at Cloudflare** (R2), removes it from its database, and only the developer's automatic check can read it. The check processes each dump soon after it arrives (it adds a short summary without any text to the crash's issue: the phone's state, the names of the events before the crash and the likely cause) and then **deletes it. A dump is deleted at most 30 days after it arrived**, processed or not.
  - **No IP address is stored.** Like any web service, Cloudflare's network sees your IP address while it delivers the request. The relay does not read it, store it or log it, and its request logs are turned off.
- **After sending,** the crash card shows "Reported as #N", a link to the issue, or "Sent" when the issue does not exist yet. **Open on GitHub** stays as the other choice for reports you want to post yourself.

All of this goes over HTTPS. Cloudflare's [Privacy Policy](https://www.cloudflare.com/privacypolicy/) and GitHub's [Privacy Statement](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement) cover their own processing.

### 6. Sending feedback to us: the feedback form

So that you can report a bug, ask for a feature, share an idea or ask a question without a GitHub account, the four feedback rows in Settings > Help & feedback (and on the page "Help make Typegrain better" there) open a form in the app. The message goes to the same crash relay as in section 5, and from there **privately** to the developer.

- **When:** only when you tap **Send** in the preview, which shows the whole message exactly as it will go. Nothing is sent while you write. If the message cannot go at that moment (no connection, the relay out of reach, or a daily limit reached), the app says so and keeps it on the phone (see the table above). It then goes by itself the next time the app or the keyboard starts, or when you open the form again, on any network. You can delete a waiting message on the form. A message that still could not go **30 days** after you first tapped Send is deleted from the phone and never sent; the next time you open the form, it says that a message was deleted.
- **What is sent:**
  - the kind you chose (bug, feature request, idea or question), the title and the text you wrote;
  - when you report an AI result (below): the name of the tool, what you say is wrong with it, your comment, and the text of the result only if you switched it on;
  - the contact you wrote (a GitHub name or an e-mail address), only if you wrote one;
  - for a bug, and only while the switch **Add the build, phone model and Android version** is on (it is on by default): the app version, your phone's maker and model, and its Android version. The form shows exactly what they are;
  - the feedback form's random id. It is a random number, not made from anything about you or your phone, and not Debug mode's install id. The relay uses it only to limit how many messages one phone can send in a day;
  - a random id for the message itself, made when you tap **Send**. It is not made from anything about you, your phone or the message. If the app sends the message again because the relay's answer never arrived, the relay uses it to see that it already has the message and does not file it twice.
- **Reporting an AI result:** the panels of Fix & style, Translate (for the AI model's translations) and Draw me (when the AI model picked the picture) have **Report**, and after a one-tap fix it is in the menu of a held Undo. It opens this form and sends nothing by itself. **The text of the result is not included** unless you turn on **Add the text of the result**, which then shows you exactly what would be added. A rewritten or corrected text can repeat parts of what you wrote, so read it before you send it. For a result made in incognito or in a field that asks for privacy, the text cannot be added at all. In password fields the AI features are off, so there is nothing to report. The text you gave the tool is never added, nor is an instruction you typed for it. The form's copy of the text stays in the phone's memory only until the report is sent or kept to be sent, or you close the form.
- **What is never sent:** logs, crash dumps, what you typed anywhere else (apart from what an AI result you add repeats), your settings, contacts, accounts or files.
- **What happens to it:**
  - The relay accepts at most 5 messages a day from one phone and 100 a day from everyone together. It stores each message in its database at Cloudflare (D1) and files it as an issue in the developer's **private** GitHub repository, which only the developer can read. Nothing is posted publicly. The issue holds the kind, when it arrived, the title, the text, and the contact and phone details if you added them, and the message's random id on a hidden line, so that a message GitHub took without answering is found again and not filed twice. It never holds the form's id.
  - Once the issue exists, the relay deletes the message from its database. It keeps only a short record (the message's id, the form's id, the time, the kind, when it was sent to GitHub and the issue number) for the daily limit and so that a message sent again is not filed twice, and **deletes that 90 days after the message arrived**. A message GitHub did not take at once is tried again, and is deleted after 90 days in any case.
  - The developer may later copy a useful bug or idea to the public project by hand, without your contact. **The message in the private repository is deleted one year after it arrived**, or sooner if you ask.
  - **No IP address is stored.** As in section 5, Cloudflare's network sees it while it delivers the request; the relay does not read, store or log it.
- **Your controls:** you see the whole message before it goes, and you can leave out the contact and, for a bug, the phone details. To have a message you sent deleted, ask the developer through the contact channel below, quoting its title and the day you sent it.

All of this goes over HTTPS. The keyboard does not learn from the form's fields, and Debug mode does not record what you type there. **Open on GitHub** on the form stays as the other way: it opens GitHub's own form or a new discussion, as in section 7, for you to post yourself from your account.

### 7. Links

Links to help pages, the source code and these documents open in your browser, some in a browser tab shown over the app. The app sends nothing with them, with one exception: **Report a bug** on the Help & feedback page (in a build without the feedback form of section 6), and **Open on GitHub** on the form for a bug, open GitHub's bug form with the app version and your phone's maker, model and Android version filled in, and nothing else. For a report of an AI result, the tool's name and what you say is wrong are filled in too, never the text of the result or your comment. As with a crash report, these are part of the web address, so GitHub receives them as soon as the page opens; they become public only if you post the issue.

### 8. No Debug mode on Google Play

The Google Play version has no Debug mode and does not update itself. It sends no typing logs, except the ones you turn on yourself in [Typing logs](#typing-logs). Test builds are different; see [Test builds with Debug mode](#test-builds-with-debug-mode).

### 9. Online speech recognition (only if you allow it)

Voice typing (from version 0.3.0) works only on your phone unless you turn off **Only on this phone** in Settings > Voice typing. It is on by default. Before it goes off, the app says what will happen and asks you to agree.

- **When:** only while you use voice typing, and only for a language your phone cannot recognize by itself. Never in incognito, in fields that ask for privacy, or in password fields.
- **What is sent, and to whom:** your voice goes to the speech recognition service that is set on your phone. It is another company's app, often Google's. It may send the audio to its servers, and it does not tell the keyboard whether it does. Typegrain sends it the language and asks for text; it sends nothing about you or about the app you are typing in.
- **Who decides how this data is used:** the company that makes that service, under its own privacy policy. We do not get the audio or the text.
- **How to stop it:** turn **Only on this phone** back on. It works at once.

### 10. Language packs and speech models (only when you ask for them)

From the versions that have them.

- **What:** a language pack holds the word lists, rules and layouts of a language, or a newer version of them. It is data, not code. A speech model is what Typegrain's own recognition needs to understand a language.
- **When:** only when you tap. **Show the languages** in Settings > Languages asks for the list of language packs, **Show what can be downloaded** in Settings > Voice typing for the list of speech models. **Download** or **Update** asks for a pack or a model. That waits for Wi-Fi, unless you turn on **Use mobile data** on the Downloads page. Opening the page asks for nothing.
- **From whom:** our own file storage at Cloudflare (`packs.typegrain-sw.com`). If the app cannot get a file there, it asks GitHub for the same file (`github.com`, which sends it from `release-assets.githubusercontent.com`).
- **What is sent:** an ordinary download request. Like any website, Cloudflare, or GitHub when it is asked, can see your IP address and the time, and which file you asked for. **The address of a file names the language of a pack, or the speech model**, so they can also see which language or model you download. Nothing you type, no settings and no id are sent.
- Before the app uses a list, a pack or a model, it checks on your phone that it is the one we published.

Cloudflare's [Privacy Policy](https://www.cloudflare.com/privacypolicy/) and GitHub's [Privacy Statement](https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement) cover their own processing.

## Typing logs

To make its corrections better, and to tune the typing simulator the developer tests the keyboard with, Typegrain can send logs of how you type to the developer. There are three levels. Each is **off** until you turn it on, and before that the app says what it sends and who sees it.

**What is built from the logs.** From the logs, a machine-learning algorithm builds a probabilistic model of typing: it calculates the miss areas around the keys, the distribution of touches, the frequencies and weights of errors, and the typing tempo. Autocorrect is tuned and tested against this model. Put simply, it learns how people miss. The model holds only numbers, no text. They remain after the logs are deleted.

The finished model holds only numbers, filed under names such as a key, a row or a kind of mistake. It is part of the app's public source code. A program of ours makes it from the logs by counting: averages and spreads of where touches land, how often each kind of mistake happens, and the pace of typing.

The switches are in Settings > Help & feedback. When you set up the app for the first time, one page of the first steps, **Help the keyboard get better**, also offers the first two levels, together with automatic crash reports (section 5). They are **off** there too. The page itself says what each of the three sends, what it never sends and who sees it, and **All details** shows the full texts of the switches. **I agree, I'm 16 or older** turns all three on with one tap. **Choose** shows them as three boxes, none of them ticked, and the button there turns on only what you ticked; the corrected words can be ticked only together with the stats. **Not now**, Back, or leaving the page turns nothing on, and nothing is sent before you agree. What the page asked about and you did not agree to, with **Not now** or with boxes left unticked, is switched off, also where its switch was still on from an older consent, and its logs waiting on the phone are deleted. You can open the first steps again from Settings > About, and change your choice any time with the switches.

- **Anonymous typing stats** (Settings > Help & feedback). **No words or text leave the phone with this level.** It sends key timings, touch positions and corrections, and facts about how the keyboard and its tools run, listed below. A key press is logged as its kind (letter, space, delete, symbol and so on), where on the key you touched it and for how long, and, for a letter, which row it is in (top, middle or bottom), never which letter or where in the row. A correction, a picked suggestion or an undo is logged as its kind (a neighbouring key hit, a letter lost or doubled, two letters swapped, a space typed or lost), where in the word it was, the word's length and how many letters changed. Other events keep only numbers, yes/no values and short names chosen by the app: which tools you used, the style or Translate engine you chose and both languages, how many characters a text had, the size of a picture or a clipboard copy, the type of the field as a number, how long the AI model took to load, the free memory, the phone's heat level, whether power saving is on, and the keyboard language. Each log file starts with your phone's maker, its Android version and the app version, and says whether you had agreed to the current text when it was begun (yes or no).
- **Also send corrected words**, on top of the stats. It is off by default; the app suggests it when you turn the stats on. It adds **the word or words you typed and what they became, only when the keyboard corrected a word, you undid a correction, a learned word was taken back or fixed, or you picked a suggestion, and only common dictionary words**: a word is kept only when it is all lower-case letters and among the 20,000 most frequent words of that language's built-in dictionary. For a correction it also adds **up to three common words the keyboard considered for it, usually including the one it chose**, kept by the same rule. Any other word, a word with digits or @, an address or a name, is sent as its length only. If any word of one of these cases, apart from those the keyboard only considered, has a capital letter, **every word of that case is sent as its length only**, those too. It never adds the words around it, the text of the field, the clipboard, phrases or the app you type in.
- **Debug mode**, in test builds only ([Test builds with Debug mode](#test-builds-with-debug-mode)): the full log, which **includes the words and text you type**.

At no level is anything logged from password, e-mail, web address or private (incognito) fields, from fields that ask not to be learned from, or while **learning from typing** is off.

**How they are sent.** Once a day at most, when the keyboard closes, on Wi-Fi or another network Android counts as unmetered, over HTTPS, to the crash relay of section 5. The relay stores each file at Cloudflare (R2), in a folder for its level, named after a random **install id** and the day. The install id is a random number, not made from anything about you or your phone, and is kept out of backups; it is shown under the switches. A log file is deleted from the phone once the relay has it. To limit abuse, the relay accepts a fixed number of files a day from one install id and from one network address; for the second it keeps a one-way code of the address, made with a secret that changes every day and is deleted after two days. **No IP address is stored.**

**Who sees them.** Logs are checked automatically by Typegrain's engine-debugging script. The developer does not read them. Only when the script finds a typing or correction mistake does an AI agent look at the log entries around that mistake, to find its cause. The AI agent is Claude, by Anthropic, working for the developer: those entries are processed by Anthropic under its own terms and [privacy policy](https://www.anthropic.com/legal/privacy), as in any chat with an AI assistant. Logs are never shared, sold or used for advertising, and they are deleted after 30 days.

**Your controls.** Turning a level off stops it and deletes the logs not sent yet; turning the stats off also turns the corrected words off. When the explanation of what the typing statistics or the corrected words send, or what they are used for, changes, the app asks you again, once, on Help & feedback: until you tap **Keep it on**, nothing it covers is sent (for the statistics, no typing logs at all; for corrected words, no words); **Turn it off** turns it off and deletes its logs not sent yet. Logs recorded before you agree to a changed text are not used for the model. Logs already sent are deleted by the relay 30 days after they arrived. To have them deleted sooner, ask the developer through the contact channel below, quoting the install id. Deleting logs does not take their part out of the numbers of a model already built.

## Age check

The switches that send data by themselves (**Send crash reports automatically**, **Anonymous typing stats**, **Also send corrected words**, and Debug mode in test builds) can be turned on only by people **16 or older**. 16 is the highest age at which the EU lets a person consent alone; we use it everywhere, with no rules per country. Typing, and everything else in the app, works the same at any age.

- **When it asks:** once, before the first of these switches is turned on: a short question, "I am 16 or older" or "I am younger". No birth date is asked. Until you answer, the switches are disabled, with a note above them in Settings > Help & feedback and a button to answer. On the first steps' page **Help the keyboard get better**, the button you agree with says that you are 16 or older, and tapping it is that answer; **I'm younger than 16** is there too, under **Choose**.
- **"I am younger":** the switches stay disabled, and any that were on are turned off, as their own switch would: logs not sent yet are deleted. You can change your answer any time in the same place.
- **Switches already on before this check:** they stay as they were until you answer; Settings > Help & feedback asks the question the next time it opens. "I am younger" then turns them off.
- **Your answer** is kept on your phone only, with the switches' consents: it is **never sent** and never written to a log. Like those consents, it is not in Android backup or in a backup file; moving to the new app on the same phone carries it along with the switches.

## What we do not do

- We do not collect what you type, and we do not send it anywhere, unless you turn on **Also send corrected words** or Debug mode (see [Typing logs](#typing-logs)).
- We do not have user accounts.
- We do not show ads, and we do not use advertising or analytics services of our own. The only usage data we get is what you turn on in [Typing logs](#typing-logs).
- We do not sell, rent or trade any data.
- Your texts are not used to train AI. If you have agreed to send logs, they are used to tune only our model of typing, and only numbers remain in it. The AI model on your phone does not learn from you. The keyboard's own small model of your words learns there, and it stays on your phone.
- We do not ask for access to your contacts, location, camera or files. We ask for the microphone only when you want to use it: for your own key sounds, when you first tap **Record** in Settings > Sound & vibration > My sounds, and, from version 0.3.0, for voice typing, after a page that says what it does. The app never listens at any other time.

## Permissions

The Google Play version asks Android for these permissions:

| Permission | What it is for |
|---|---|
| Vibration | Key vibration |
| Internet | The downloads, the ML Kit traffic, the crash relay, the feedback form and the typing logs described above |
| Network state | To see whether the phone is online, and whether it is on Wi-Fi or a metered network. A download set to Wi-Fi only then waits for Wi-Fi, the list of models says when the phone is offline, and typing logs go only on Wi-Fi or another unmetered network. ML Kit's own code asks for this permission too. Nothing is sent with it. |
| Foreground service (data sync) | A model download goes on with the screen off. The service runs only while something downloads, and shows a notification while it runs. |
| Notifications (Android 13 and newer) | The progress notification of a model download. Android asks you the first time you start a download. If you refuse, downloads still run. |
| Keep the phone awake | Keeps the processor running while a model downloads with the screen off. It is released when the downloads end, and after 6 hours at the latest. |
| Microphone | **Voice typing** (from version 0.3.0), only while its panel is open and listening. Before Android asks, a page in the app says what the microphone is for, and nothing listens until you agree there. If you refuse, everything else works as before. **Your own key sounds** on Settings > Sound & vibration > My sounds, only while you record there (at most a minute). Android asks you the first time you tap **Record**; if you refuse, you can still pick a sound or video file. That recording is not saved: only the short sounds cut from it, on your phone. |

AndroidX, a library from Google inside the app, also adds a permission of the app's own (`DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`). Only apps signed with the app's own key can hold it. It keeps the app's internal messages from other apps and gives no access to anything on the phone.

Builds from outside Google Play (test builds and the APKs on GitHub Releases) also ask for two install permissions, to update themselves, and for one to offer to remove the app's older version after a move to the new one (see [Test builds with Debug mode](#test-builds-with-debug-mode)). The Google Play version has none of the three. An APK from GitHub Releases that Obtainium installed leaves its updates to Obtainium: it does not check for updates itself, so it sends nothing for them.

The background photo comes through Android's photo picker, which gives the app only the one photo you pick, without a storage permission. A sound or video file for your own key sounds comes the same way, through Android's file picker.

## Security

- Everything the keyboard keeps is stored in the app's private storage, which other apps cannot read.
- All downloads and connections use encrypted HTTPS. When a server sends the app's own code on to another address (a redirect), the app follows it only to an HTTPS address and refuses plain http.
- The AI model is checked against a fixed fingerprint (SHA-256) before it is used, so a changed file is rejected.
- The code is open, so anyone can check these statements.

## Children

Typegrain is a general keyboard for people aged **13 or older**. It is not made for children, and we do not knowingly collect data from children. The keyboard sends nothing about what is typed unless someone turns on the switches below, so this does not change when a child uses it. The switches that send crash reports and typing logs by themselves can be turned on only by someone who says they are 16 or older ([Age check](#age-check)). Two things are not behind that question, because each goes only when someone taps to send it: a crash sent with **Report** (section 5) and a message in the feedback form (section 6). **If you are under 16, do not write personal data in the form** (your name, an e-mail address, a phone number, where you live or go to school), and leave the contact field empty, or ask a parent to send the message. The form is not for children under 13; if we learn that a child under 13 sent a message, we delete it. The ML Kit technical data in section 2 is the same for every user.

## Our website, typegrain-sw.com

The site has no analytics, no advertising and no trackers, and sets no cookies of its own. If you choose the light or dark look, that choice is saved in your browser and is not sent to us. The site is delivered by Cloudflare, which processes your IP address and the technical details of the request to deliver the page and to protect it.

**Sign-up for the test.** If you write your e-mail address into the form and press the button, you ask us to add it to our list of testers in Google Play and to write to you about the test. The legal basis is your consent.

- **What we store, and where:** your address and the language of the page, in a database of Cloudflare (D1). Our AI agent, Claude Code by Anthropic, takes them from there and adds the address to the list; where it sees the address in doing so, Anthropic processes it under its own terms.
- **For how long:** the address is deleted as soon as the last mail about your request is sent and nothing else is to be done, and after 14 days if it could not be added. If Google has no account with your address, we tell you so and delete it then. One sign-up brings at most two mails.
- **While the page waits:** it asks our server with a random number whether your address is on the list. For this we keep a code of that number together with a code made from your address exactly as you wrote it, and delete this pair after an hour. Nothing of this is saved in your browser.
- **What stays:** a code made from the address with a secret key (HMAC-SHA-256) and which mails went to it, so that nobody can flood an address with mail. It is deleted after 30 days.
- **The list of testers** is kept by Google, in Google Play. Your address is in it until the test ends, you take yourself out or Google no longer knows an account with it. Google and we can see it.
- **The testers' group** is only for people who join by themselves, without the form. It is a service of Google (Google Groups). Your address is in it until the test ends or you leave it. The owner of the group can see the addresses in it.
- **Taking yourself out:** the link in the mail, or "Unsubscribe" in your mail program, carries your address encrypted. Using it stores the address again until it is out of the list, and stops mail about the test for 30 days. If you come back through the link in our mail, your address is stored again and you can get mail from us again.
- **From your IP address** we make a code, to limit the number of requests from one network. It is deleted after at most two days.
- **Cloudflare Turnstile** checks that you are not a robot. It loads when you start to fill in the form, and processes your IP address and technical details of your browser under [Cloudflare's Turnstile privacy addendum](https://www.cloudflare.com/turnstile-privacy-policy/).
- **Cloudflare Email Service** delivers the mail. It handles your address for that, keeps delivery logs for up to 31 days, and keeps an address to which mail could not be delivered on a list of blocked addresses.
- **We cannot see** whether you accepted the invitation in Google Play, and we cannot accept it for you.

**Mail to us.** Mail to support@, beta@, privacy@, security@ and hello@typegrain-sw.com is received by Cloudflare (Email Routing), which passes it on to our mailbox at Gmail (Google). We use it to answer you and to solve the problem. The legal basis is our legitimate interest in answering, or the steps you ask us to take.

- **An AI agent helps us read it, and people read it too.** The agent is Claude Code by Anthropic; for that the text of your mail is processed by Anthropic, under Anthropic's terms and [privacy policy](https://www.anthropic.com/legal/privacy), as in any chat with an AI assistant.
- **How long we keep it:** until the matter is closed, and at most 12 months after the last message. A report of a vulnerability is kept until it is fixed and published. Then we delete it, also from the trash.
- **To have it deleted sooner,** write to privacy@typegrain-sw.com from the same address. We delete it within 30 days and tell you when it is done. We keep only what the law makes us keep.
- Please send no passwords and no private texts.

**The video** on the keyboard's page is on YouTube. Nothing is loaded from there until you tap. After that, Google's privacy policy applies.

## Who processes data for us, and why we may

When something is sent to us, these companies process it for us: **Cloudflare** (the crash relay and its storage; the storage that language packs and speech models are downloaded from; our website, its sign-up database, the Turnstile check and our mail) and **GitHub** (issues made from crash reports, the private repository that holds feedback, and the spare copies of the downloads). **Google** holds our mailbox (Gmail), the list of testers and the testers' group. **Anthropic** processes, under its own terms, what our AI agent looks at: typing-log entries around a mistake, mail to us and testers' addresses. These companies may process data in countries other than yours, including the United States.

We send or keep data on our side only because you asked: you agreed in the app (crash reports and typing logs, which you can withdraw at any time with the same switches), you tapped **Send** (the feedback form), you signed up on our website, or you wrote to us. Where the law asks for a legal basis, it is your consent; for mail to us it is the one named under [Our website](#our-website-typegrain-swcom). You are not obliged to give us any data: the keyboard works the same without it.

## Your choices and rights

Apart from feedback you choose to send through the form (below), and your address while a sign-up on our website is handled, we hold no personal data about you on any server of ours. Mail you write to us is in our mailbox (see [Our website](#our-website-typegrain-swcom)). Crash reports you send through the crash relay (section 5) hold no name, account, IP address or anything you typed, and outside Debug mode no identifier at all, so nothing links a report to you and we could not find yours if you asked. Instead they are deleted automatically: the relay's records after 90 days, the dumps (kept only in the relay's storage, never in a repository) once they are processed and in any case 30 days after they arrived. The public GitHub issue a report opens stays, but it holds no personal data. Reports sent while Debug mode was on carry its install id; see [Test builds with Debug mode](#test-builds-with-debug-mode) for having those deleted. Everything else the app keeps is on your phone and under your control, as described above.

**Feedback you sent through the form** (section 6) is different: it is your own words, and may hold your contact. The relay drops its copy once the message is filed and deletes its short record after 90 days; the message itself stays in the developer's private repository for one year and is then deleted. You can ask the developer to delete it sooner, or to tell you what it holds, through the contact channel below.

For data that Google handles (ML Kit, Google Play services, Android backup) or that GitHub handles (a crash report that reached GitHub), use their privacy tools.

**Crash reports you posted on GitHub.** You can edit the text of an issue or comment you posted, from your own GitHub account. You cannot delete the issue yourself: on GitHub, only the owner of the repository can delete an issue. To have an issue deleted, ask the repository owner, by commenting on the issue or through the contact channel below. A report that reached GitHub only because you opened the page, without posting, never reaches us; GitHub handles it under its Privacy Statement.

Depending on where you live, the law may give you rights over your personal data, such as access, correction or deletion. If you have a question about them, contact us.

## Test builds with Debug mode

This section is only for testers who install a test build from the developer, outside Google Play. The Google Play version has none of this.

In a test build, Debug mode changes the promises above. **While Debug mode is on, what you type is recorded on your phone, and you can send it to the developer.** "What you type stays on your phone" is then not true.

Debug mode is **off** by default.

**Asking first.** Before Debug mode turns on, the app shows a dialog: what it records, what it never records, that turning it on is consent to send the full log, words and text included, through the developer's crash relay, where Typegrain's engine-debugging script checks it automatically: the developer does not read it, and an AI agent looks only at the log entries around a mistake the script found (see [Typing logs](#typing-logs)); and that turning it off deletes its full logs not sent yet. Turning it off asks again, and says whether Anonymous typing stats (and corrected words) go on because their own switch is on. Debug mode turns on only when you tap **Turn on**. **Cancel** leaves it off.

**Recording on the phone.** While Debug mode is on, the keyboard writes a log in the app's private storage. The log holds:

- the keys you press, where you touched each key and for how long;
- what the keyboard corrected and why, the suggestions shown while you type, and the suggestions, emoji and phrases you picked;
- the name of the app you type in and the type of the field;
- **the text of the field**: up to 4,000 characters before the cursor and 1,000 after it, so up to 5,000 characters. It is recorded when the keyboard closes, and when a field you typed in turns empty, which usually means the message was sent;
- for voice typing: which speech recognizer listens, the language, times, error codes, and whether there was sound;
- at the start of each log file: your phone's maker and model, its Android version, and the app version.

What you dictate is never in the log. Once you have used voice typing, neither is text that a field already held when you opened it.

Nothing is recorded in password, e-mail, web address or private (incognito) fields, in fields that ask not to be learned from, or while **learning from typing** is turned off.

Before a line is written, the keyboard looks in it for e-mail addresses and numbers and takes them out of the text, and every digit becomes a star (a phone number, a PIN, a code, a card number, but also a year, a date, a time or a price): an address becomes stars, one for each character, and every digit one star (a circled or superscript number, a fraction and a Roman numeral count as digits; Chinese numerals are letters and stay), so only the length stays. Numbers the app writes itself (times, counts), the app's package name, names the app chooses itself (a language, a model, a tool, an error class) and the phone and app version at the top of a file are not typed text and stay. The words the suggestion strip shows are typed text, and every digit in them is a star too. This catches an address typed in an ordinary text field, which the field type does not mark. The keys are logged one by one as you press them, so a digit key is written as a star at once, and the keys typed after an `@` are written as stars until the word ends. This is a search, not a promise that nothing slips through: what you typed before the `@` of an address stays readable in the single key events typed before the `@` was there, and an address in an unusual form may be missed. A word that begins with an `@` (a mention such as `@name`) is not taken for an address and stays readable, and while the keyboard does not know the text of the field (after Backspace, a cursor key or a paste) it hides what you type only if an address was typed, pasted or read there before. **The part of an address before the `@` stays** in the key events, and may stay in the events that report the word being typed so far, because it is written before the `@` is typed.

The logs waiting on the phone take at most 10 MB together. When a new log file starts and they would take more, the oldest are deleted first.

**Crash dumps.** A crash report kept in Debug mode carries a dump, which goes with it when it is shared or reported. It holds the last 200 debug events before the crash and the app's own last log lines, both with every word taken out before the dump is kept (as described in section 5): unlike the log itself, a dump never holds keys you pressed, words or field text. Neither is kept from password or private fields, or while incognito is on. The dump is never put in the link that opens GitHub's crash form. A report sent through the crash relay (section 5) takes its dump along; the relay keeps it only in its own private storage, never in a repository, and deletes it once it is processed and at most 30 days after it arrived. While Debug mode is on, the report also carries the install id.

**The install id.** The first time you turn Debug mode or the typing logs on, the app makes a random install id. It is a random number, not made from anything about you or your phone. Logs sent go to a folder named after it, and it is written in the short text that comes with a shared zip, so the engine-debugging script can tell one tester's logs from another's without knowing who you are. It is kept out of backups, so a restored or new phone gets its own. **New install id** on the Debug page replaces it: later logs then go to a new folder.

**Sharing logs (no token needed).** **Share logs** on the Debug page puts the waiting logs and the crash reports kept on the phone into one zip file and opens Android's share sheet. The zip goes only to the app you pick (for example e-mail or a chat), and from there to whoever you send it to. That app can read only this zip, nothing else in the app's storage. A zip you send to the developer is handled like logs sent through the relay: the engine-debugging script checks it, the developer does not read it, and it is deleted after 30 days; the message you write with it is read like any message to the developer. Sharing deletes nothing: the logs stay on the phone until they are sent or you turn Debug mode off. While Debug mode is on, **Report a bug** on the Help page offers to attach the same zip in the same way, with a short report to fill in; GitHub's bug form itself cannot take a file from a link. The zip stays in the app's cache until the next share, until you turn Debug mode off, or until Android clears the cache.

**Sending (no token needed).** Turning Debug mode on is consent to send its full log, which includes the words and text you type, through the crash relay. If Debug mode was already on in an earlier version that did not send logs this way, nothing of its log is sent until you agree: the Debug page asks each time it opens, the logs stay on the phone meanwhile, and the logs recorded before you agree are never sent. The app asks in the same way when what the log is used for changes. While Debug mode is on, the logs are sent as described in [Typing logs](#typing-logs): at most once a day, when the keyboard closes, on an unmetered network, through the crash relay, at the **full** level; **Send logs now** on the Debug page sends them at once, on any network. Who sees them, and the 30 days, are as in that section. Crash reports are not sent with the logs: they go only through the crash card, as in sections 4 and 5. A log file is deleted from the phone once the relay has it.

**Updates (no token needed).** While Debug mode is on, a test build asks the crash relay for new test versions and installs them, once their SHA-256 matches the one the relay gives. The request carries no id and nothing you typed. Only when the relay has no test version, the app asks the developer's private GitHub repository instead, with a personal GitHub access token saved on the Debug page, even when Debug mode is off. After the first update, later ones can install without asking. The token only reads that repository; logs do not use it. Test versions are signed with the developer's test key, so a test version and a released version cannot update each other.

**Your controls:**

- **To stop recording and delete the logs on the phone:** turn Debug mode off. The app asks first, then deletes Debug mode's full logs waiting on the phone and any zip made to share them; logs of Anonymous typing stats stay while their own switch is on, and the dialog says so. Crash reports are not deleted: they belong to the crash card.
- **To stop sending logs:** turn Debug mode off (and the typing-log switches, if you turned them on). **To stop updates:** turn Debug mode off and delete the token.
- **To delete crash reports kept in Debug mode:** with **Offer to report crashes** off, the crash card does not show them. Turn **Offer to report crashes** on: the card then lists them, and you can dismiss them there. Otherwise up to 3 stay on the phone until you clear the app's storage or uninstall the app.
- **To delete logs that were sent** before their 30 days are up, logs or crash reports uploaded to the developer's repository by earlier test builds, or crash reports sent through the crash relay while Debug mode was on (they carry the install id): ask the developer through the contact channel below. A zip you shared is in the hands of the app you picked and the people you sent it to.

The token is encrypted with a key kept in the phone's secure keystore. A test build also asks Android for two extra permissions, to install updates and to install them without asking.

## Changes to this policy

When the app changes how it handles data, we update this policy first, change the version and date at the top, and describe the change in the app's release notes. All past versions stay visible in the history of this file on GitHub. If a change means that more data leaves your phone, the app will tell you in the app before the change takes effect.

## Contact

The developer is **TypeGrain**. For questions about this policy or about privacy in Typegrain, and to have feedback, logs or crash reports deleted, write to **privacy@typegrain-sw.com**. For help with the app, write to **support@typegrain-sw.com**. These are the private ways to reach us.

You can also open an issue at <https://github.com/TypeGrain-SW/SmartAIKeyboard/issues>. GitHub issues are public, so please do not post private information there.
