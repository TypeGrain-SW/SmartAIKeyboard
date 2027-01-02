# Google Play Data safety: answers

**Version 1.1 · 1 January 2027**

These are the answers for the **Data safety** form in Play Console (App content > Data safety). Each answer points to an item in the [data inventory](data-inventory.md) (N = network, S = storage). The answers must match the [privacy policy](privacy-policy.md). Google checks that they do.

Sources read on 2026-12-10:
- Play Console Help, [Provide information for Google Play's Data safety section](https://support.google.com/googleplay/android-developer/answer/10787469);
- Play Policy Center, [User Data](https://support.google.com/googleplay/android-developer/answer/10144311);
- Google, [ML Kit data disclosure](https://developers.google.com/ml-kit/android-data-disclosure) and [ML Kit Terms & Privacy](https://developers.google.com/ml-kit/terms).

The first two were read again on 2026-12-22 for the closed test (#675), and on 2026-12-26. Google's help page is the reference. Re-read it before submitting, because the form changes.

**A closed test needs this form.** Google exempts only apps that are active exclusively on the internal testing track.

Checked against the code on `origin/master` at `0693e23` (2026-12-12): the typing logs and their consent dialogs (#336, N7b) and the release updater (#335, N16) included. Checked again at `e9bf2238` (2026-12-22): My sounds and its microphone (S28), copied pictures (S5) and lens speech (S29) add no collected data type.

## The rules that decide the answers

Summarised from Google's Data safety help page:

- **Collected** means sent off the user's device by the app. Data that is only processed on the device is not collected and is not declared.
- **Shared** means passed to a third party. A transfer the user starts and expects (for example, the user chooses to post something) is not counted as sharing. Neither is a transfer to a service provider that works on the developer's instructions.
- **Libraries count.** What an SDK in the app collects or shares must be declared as if the app did it. That includes ML Kit.
- **Deletion** counts as offered when users can ask for it, or when the collected data is deleted or anonymized automatically within 90 days (read 2026-12-22).
- **Every app fills in the form,** even one that collects nothing, and every app needs a privacy policy.

## Which build the answers are for

The answers depend on two open decisions (see [inventory § 5](data-inventory.md#5-findings-to-act-on-before-release)):

| Build | Debug mode and self-updates | ML Kit Translate | Result |
|---|---|---|---|
| **A (recommended, built)** | Removed from the Play build | Included | Collects two data types, through ML Kit only |
| B | Removed | Not included | Collects nothing |
| C | Kept | Included | Collects typing data as well. Needs a prominent disclosure with consent. **Not recommended.** |

"Self-updates" means both updaters: the development one (N8, N8a) and the release one (N16), which every release build has unless it is built with `-PreleaseUpdates=false`. The release updater skips its check, and so sends nothing, in an install Obtainium made (#457, `UpdateRoute`); the Play build has no updater at all.

Build A is the one the project makes (#180): the `play` build type, `./gradlew :app:bundlePlay`, which release.yml builds for every release tag with the crash relay's address. It does not compile Debug mode or either updater, so it needs no `-PreleaseUpdates` flag, and its manifest has neither install permission; CI checks each Play APK for them (`tools/check_play_build.py`). The "Help make Typegrain better" typing logs (#336) stay in it, off until the user turns them on, so the relay rows below apply. The other builds are not for Google Play:

| Build | Gradle | Debug mode and dev updates | Release updater (N16) | Install permissions | Where it goes |
|---|---|---|---|---|---|
| Play | `bundlePlay` / `assemblePlay` | Not in the build | Not in the build | None | Google Play |
| Release | `assembleRelease` | In the build, off by default | On; skipped in an install by Obtainium (#457) | Both | GitHub Releases |
| Dev | `assembleDebug` | In the build, off by default | Off | Both | Testers (dev builds) |

The table assumes a build **without a crash relay address**. The release build has one (`release.yml` passes `-PcrashRelayUrl`), and with it the app also has the crash relay, the feedback form and the typing-log switches. Each of those adds its own rows: see [Crash relay](#crash-relay-only-in-a-build-with-a-relay-address), [Feedback form](#feedback-form-only-in-a-build-with-a-relay-address) and [Typing logs](#typing-logs-only-in-a-build-with-a-relay-address).

The main answers below are for **build A**. The sections after them list what changes for B and C.

## Answers for build A

### Section 1: Data collection and security

| Question | Answer | Why |
|---|---|---|
| Does your app collect or share any of the required user data types? | **Yes** | ML Kit sends Google an installation identifier and diagnostics (N3). Without a relay address, nothing else leaves the phone as user data. With one, the crash relay, the feedback form and the typing logs add theirs (sections below). |
| Is all of the user data collected by your app encrypted in transit? | **Yes** | Google says ML Kit uses HTTPS (N3). All of the app's own connections are HTTPS (N1, N2, N14, N15: the model catalogue and downloads refuse any other link, also after a redirect). |
| Do you provide a way for users to request that their data is deleted? | **No** | We hold no user data. The ML Kit data is held by Google, and the app cannot delete it. The app has no accounts, so Play's account-deletion URL rule does not apply. What the app keeps on the phone can be deleted in the app (S1-S17), but the form asks about collected data. In a build with a relay address the answer is **Yes**: feedback and typing logs can be found again (see [Feedback form](#feedback-form-only-in-a-build-with-a-relay-address) and [Typing logs](#typing-logs-only-in-a-build-with-a-relay-address)). |

### Section 2: Data types

Declare only these two:

| Category > type | Collected | Shared | Processed ephemerally | Required or optional | Purposes | Why |
|---|---|---|---|---|---|---|
| **Device or other IDs** | Yes | **Yes** | No | **Optional** (only after the user opens Translate or downloads a pack) | **Analytics** | ML Kit sends a per-installation identifier, and Translate uses Firebase installations (N3). Google's definition of this type names the Firebase installation ID as an example. |
| **App info and performance > Diagnostics** | Yes | **Yes** | No | **Optional** | **Analytics** | ML Kit sends performance metrics, error codes, API configuration, event types, device model and OS version, and the languages used (N3). Google says this is "used for diagnostics and usage analytics". |

**Why "Shared: Yes"?** The ML Kit library sends the data to Google, and the ML Kit Terms say Google uses the metrics to maintain and improve ML Kit: its own purpose, so we do not count Google as a service provider here. Google's disclosure says ML Kit "does not transfer this data to third-parties", so "No" could be argued; "Yes" is the careful answer (2026-12-26).

**Optional, not required:** the keyboard works fully without Translate. ML Kit starts first when the user opens the Translate panel, or taps Download for a language in Settings > On-device AI. After that, opening Settings > On-device AI starts it too, because that page shows which packs are on the phone (N3). On a phone restored from backup, the Settings page can start it before Translate is opened there.

### Declared as not collected, and why

| Data | Why it is not declared |
|---|---|
| Typed text, words, corrections, personal model, per-app languages (S1-S4) | Processed and stored only on the phone. One exception, only in a build with a relay address and only after the user turns it on: **Also send corrected words** sends the words of four cases only: a correction (the word or words typed, what they became, and up to 3 words the keyboard considered, usually including the one it chose), an undo, a learned word taken back or fixed, and a picked suggestion; common dictionary words only, and every word of a case as its length when any word of it, apart from the candidates, has a capital (N7b). It is declared under [Typing logs](#typing-logs-only-in-a-build-with-a-relay-address). |
| Clipboard history, copied pictures included (S5, S6) | Only on the phone, and left out of backup. |
| Text given to the on-device AI or to ML Kit translation (S10, N2) | Processed on the phone. Google says ML Kit does not send input or output to Google. |
| Background photo (S13) | Only on the phone. The app gets only the one photo the user picks, through Android's photo picker. |
| Voice typing with **Only on this phone** on, the default (N18, #53, from version 0.3.0; "Audio: voice or sound recordings") | The phone's on-device recognizer gets the audio, or Typegrain's own recognition records it and holds it in memory only; nothing leaves the phone. What happens with it off is **not** covered by this row: see the decision in [data-safety-form.md](../play-listing/data-safety-form.md). |
| The user's own key sounds and the recording they are cut from (S28, #542; "Audio: voice or sound recordings") | Processed and kept only on the phone, and left out of backup. The microphone is used only on Settings > My sounds while the user records; the recording stays in memory and is dropped once the sounds are saved; nothing of it is sent, logged or put in a crash report. A sound or video file the user picks comes through Android's file picker; of a video only the sound track is read (#701). **Checked 2026-12-22:** the form asks about data that leaves the phone, not about permissions. Google's help page says data "only processed locally on the user's device and not sent off device" is not collected, so **Audio** stays undeclared although the app holds `RECORD_AUDIO`. The My sounds page also says, under its **Record** button, what the microphone is used for and what is kept (`my_sounds_privacy`), before Android asks. |
| Keys spoken by lens mode (S29) | Off by default. The key's name goes to the phone's own text-to-speech engine, with a voice that needs no network; the app sends nothing off the phone. It does hand data to another app on the phone, at the user's request, which Google does not count as sharing when the user expects it. |
| Crash reports (S14, N6) | Kept on the phone, and, without a relay address, the app makes no network request with them (Debug mode no longer uploads them with its logs since #336; see [Build C](#build-c-debug-mode-kept-not-recommended)). But tapping Report hands the report to the browser inside a GitHub URL, so GitHub receives it as soon as the page opens, before the user posts anything. Whether that is collection or sharing is a separate question with its own reasoning: see [Crash report links](#crash-report-links). In a build with the crash relay (N12), reports sent through it are collected: see [Crash relay](#crash-relay-only-in-a-build-with-a-relay-address). |
| Help & feedback links (N10) | In a build without the relay (in one with it, the rows open the form instead: see [Feedback form](#feedback-form-only-in-a-build-with-a-relay-address); its **Open on GitHub** works as described here). The user's browser opens a GitHub page; the app makes no network request. Only **Report a bug** carries data: the app version and the phone maker, model and Android version, in the URL, so GitHub receives them when the page opens; for a report of an AI result (#676) also the tool's name and what is wrong, never the result's text. Same reasoning as [Crash report links](#crash-report-links), with less data and no crash log. |
| AI model download (N1) | A file download that the user starts. No user data is sent; Hugging Face sees only what any web server sees. |
| Model catalogue and model downloads (N14, N15, #327) | Requests to `huggingface.co` (and, for a pasted link, its own https host) for the public list of models, a model's files, and the files the user taps Download for. The requests are fixed or name only the model; no user data is sent. The optional Hugging Face token (S23) is the user's own credential for Hugging Face, sent only to `huggingface.co` to open gated models, never to us; it is not user data the developer collects. |
| Language packs for the keyboard and speech models for Typegrain's own recognition (N17, #1040, #997) | Requests to `packs.typegrain-sw.com` (our storage at Cloudflare) or, when a file cannot be had there, to GitHub Releases, for the list of packs and models, and the pack or model the user taps Download or Update for. Fixed addresses; that of a pack names its language, that of a speech model names the model, so the receiver sees which one is downloaded, with the IP address any request has. No text, no settings, no identifier. |
| Translation pack download (N2) | A download that the user starts. The ML Kit metrics around it are declared above. |
| Fonts (N5) | Google Play services, another app on the phone, fetches them. Our app sends it only a font name. |
| Settings, recent emoji and feature-use counts in Android backup (S7, S8, S33) | The system backs them up into the user's own Google account. The developer has no access. |

### Crash report links

**What happens (N6):** the Report button hands the user's browser a `github.com/.../issues/new?...` URL. The crash report is in that URL: crash kind, time, app version, phone maker, model and Android version, process name and stack trace, with no exception messages and no typed text. **GitHub receives the report as soon as the browser loads the page,** even if the user closes it without posting. Posting is the step that publishes it as a public issue.

The two questions in the form are separate, and each needs its own reasoning. The sharing exemption below answers only the sharing question; it says nothing about collection.

**1. Is it collected?** Google: "'Collect' means transmitting data from your app off a user's device." Google lists no exemption from collection for user-initiated transfers, and its help page does not mention data that the app hands to a browser.
- **For "not collected":** the app makes no network request. The browser, another app, sends the report, and it goes to GitHub, not to us. We receive nothing unless the user posts the issue.
- **Against:** the app builds the URL with the report in it and opens it, so the report leaves the phone as a direct result of the app's action. A reviewer could count that as transmission "from your app".
- **Our reading:** probably not collected, because the app does not transmit it and we do not receive it. This rests on the definition of collection only. It is not settled, so the Play build, which has the relay, declares **Crash logs** as Collected and Shared anyway.

**2. Is it shared?** Google's sharing definition covers "transferring user data from your app to another app directly on the device", and the browser is another app. So handing the report to the browser is sharing unless an exemption applies. Google exempts a transfer when "the user reasonably expects the data to be shared". Tapping **Report** is a specific user action. The crash card says, before the tap: *"Report opens GitHub in your browser with this report filled in. GitHub receives it when the page opens; it becomes public only if you post it. Copy shares it without opening GitHub."* (`[crash-reports] CrashCard.kt:79-83`). With that text, the user can reasonably expect GitHub to receive the report.

**Answers:**
- **For a build without the relay:** do not declare it, on the two readings above. Keep the card text as it is; it is what makes the sharing exemption hold.
- **Conservative alternative:** declare **App info and performance > Crash logs** as **Shared** (with GitHub), **Optional**, purpose **App functionality**. Counted as collected, it is marked **Collected** too.
- **Alternative that removes the question:** open an empty issue form and copy the report to the clipboard, so that nothing reaches GitHub until the user pastes and posts it. The card's **Copy** button already does the copy part.

### Crash relay (only in a build with a relay address)

**What happens (N12):** in a build made with `-PcrashRelayUrl` (the release build passes the address in `tools/crash-relay-url.txt`), **Report** on the crash card sends the crash to our own Cloudflare Worker after a one-time consent, and **Send crash reports automatically** (off by default, same consent) sends new crashes at the next start. The app makes the request itself, so this **is collection**. The Worker keeps reports for 90 days, opens a public GitHub issue (stack, app version, phone; never the dump), and keeps the dump privately in its own storage (Cloudflare R2), never in a GitHub or other git repository (#257); there the developer's automatic check processes each dump soon after it arrives and deletes it once processed, and the relay deletes any dump 30 days after it arrived in any case. It stores no IP address. A dump never holds typed text, in any mode: the app takes every word out of it before it is kept or sent (`DumpScrubber`, S14). Without a relay address (the default build), none of this exists, and the answers above stand unchanged.

If the Play build has a relay address, add:

| Category > type | Collected | Shared | Processed ephemerally | Required or optional | Purposes | Why |
|---|---|---|---|---|---|---|
| **App info and performance > Crash logs** | Yes | **Yes**: the stack, the app version and the phone model are shared publicly as a GitHub issue; the dump is not | No | **Optional** (the user taps Report after a consent, or turns automatic sending on) | **App functionality**, **Analytics** | Kind, time, process, stack with class and method names (N12). The public issue counts as sharing (decision 2026-12-11): it is published to everyone, not only used by us. |
| **App info and performance > Diagnostics** | Yes (already declared for ML Kit; add this purpose) | No | No | **Optional** | **App functionality**, **Analytics** | The dump: memory, thermal status, uptime of the app and the phone, keyboard language, last tool, Debug mode and incognito on or off; the phone maker, model and Android version and the app version (N12, S14). |

- **Device or other IDs** does not change for the crash reports of build A: a crash report carries the install id only while Debug mode is on, and build A has no Debug mode. In build C, the install id goes with relay reports too. The typing logs carry it with every upload, Debug mode or not: see [Typing logs](#typing-logs-only-in-a-build-with-a-relay-address).
- **Encrypted in transit:** still **Yes** (HTTPS only; the build refuses a non-https relay address).
- **Deletion request:** for the crash reports alone, answer **"No"**: users cannot request deletion because nothing identifies them, and the data is deleted automatically. (The feedback form and the typing logs, in the same builds, change the answer to "Yes"; see their sections.) Reports carry no identity (the install id goes only in Debug mode, which the Play build does not have); the relay's D1 records are deleted after 90 days, and dumps (in the relay's R2 storage only) once processed, and at most 30 days after they arrived. The public issue stays, but it holds no personal data (stack, app version, phone model).
- **Prominent disclosure:** the consent dialog before the first send (`crash_relay_consent_text`) says what is sent, what is never sent, where it goes and for how long. Sending starts only after **Send** or **Turn on**.

### Feedback form (only in a build with a relay address)

**What happens (N13, S21):** in the same builds as the crash relay, the four feedback rows open a form in the app. When the user taps **Send** in its preview, the app posts the message to our Worker (`/v1/feedback`), which files it as an issue in the developer's **private** GitHub repository. The app makes the request itself, so this **is collection**. It holds what the user wrote (kind, title, text), a contact only if the user wrote one, for a bug the app version, phone maker, model and Android version unless the user switched them off, and the form's own random id (used only for the relay's limit of 5 messages per phone per day). The Worker stores no IP address, drops the message from its database once the issue is filed, and deletes the remaining record, the message's random id included, 90 days after it arrived. The issue in the private repository is kept for one year, then deleted (decided 2026-12-22; to be automated by #694, inventory finding 14). A message the app could not send is kept on the phone for at most 30 days from the first Send, then deleted unsent. Without a relay address, the rows open GitHub as in N10, and nothing here applies.

If the Play build has a relay address, add:

| Category > type | Collected | Shared | Processed ephemerally | Required or optional | Purposes | Why |
|---|---|---|---|---|---|---|
| **App activity > Other user-generated content** | Yes | No | No | **Optional** (only when the user writes a message and taps Send) | **App functionality** | The title and text of the message (N13): the user's own feedback to the developer. In a report of an AI result (#676) also the tool's name and, only if the user switches it on for that report, the text the AI wrote. |
| **Personal info > Email address** | Yes | No | No | **Optional** (the contact field is optional and may be empty) | **App functionality** (to answer the message) | The contact field takes a GitHub name or an e-mail address (N13). |
| **Personal info > User IDs** | Yes | No | No | **Optional** | **App functionality** (to answer the message) | A GitHub name in the contact field: Google's definition names an account name. |
| **Messages > Other in-app messages** | Yes | No | No | **Optional** (only in a report of an AI result with the text switched on) | **App functionality** | The AI's text can repeat parts of a message the user wrote (N13, #676). |
| **Device or other IDs** | Yes (already declared for ML Kit; add this purpose) | No | No | **Optional** | **Fraud prevention, security, and compliance** | The form's random id, the relay's per-phone daily limit key (N13, S21). It is not the issue and is never shown to anyone. |
| **App info and performance > Diagnostics** | Yes (already declared) | No | No | **Optional** | **App functionality** | For a bug with the switch on: the app version, the phone maker and model, and the Android version (N13). |

- **Shared: No.** The message goes to our Worker and into the developer's own private repository; GitHub stores it as our service provider. Nothing is published. If the developer later copies a bug or idea to the public project by hand, that is the developer's own text, without the contact.
- **Deletion request:** feedback is the one thing users can identify (by its title and day), so the answer for a build with the form is **"Yes"**: users ask through the privacy policy's contact channel. The channel is privacy@typegrain-sw.com (decided 2026-12-22). This changes the "No" in section 1 and under Crash relay.
- **Encrypted in transit:** still **Yes** (HTTPS only, the same address check as the crash relay).
- **Reports of AI results (#676):** no new data type. **Report this result** on the keyboard opens this form and sends nothing by itself. The result's text is off until the user turns on a switch that shows exactly what would be added; it is not offered for results from incognito or private fields, and in password fields the AI features are off. The user's own text is not added, but a rewritten text can repeat parts of it. **Messages > Other in-app messages** is declared for it too (the table above).
- **Prominent disclosure:** not needed beyond what is there: the user writes the message and sends it from a preview that shows every field, the form's id included (only the message's own random id, made at Send so the relay does not file a retry twice, is not shown), and says that it goes privately to the developer (`feedback_preview_private`, `feedback_preview_id`). The form also says that the keyboard does not learn from its fields and that Debug mode does not record them (`feedback_form_privacy`).

### Typing logs (only in a build with a relay address)

**What happens (N7b, S15b, S18):** in the same builds as the crash relay, Settings > Help & feedback has two **Typing logs** switches, both off by default. Each asks for consent first, in a dialog that says what it sends and who sees the logs (`logs_stats_consent_text`, `logs_words_consent_text`, `logs_access`); nothing is recorded for sending until the user taps **Turn on** (or **Send them too**).

The first start's wizard also offers them, with **Send crash reports automatically**, on its page **Help the keyboard get better** (#1180, `WizardPages.kt`, `FirstWizard.kt`). All three stay off there until the user agrees. The page itself is the disclosure: what each sends, what it never sends, how often, who sees it and for how long, before the buttons; **All details** shows the full consent texts of the switches. **I agree, I'm 16 or older** turns all three on; **Choose** shows three boxes, none ticked, and its button turns on only the ticked ones (the corrected words only on top of the stats). They write the same prefs, consent versions and age answer as the switches and their dialogs (`WizardConsents.agree`). **Not now**, Back, Home or leaving the wizard turns nothing on. What the page asked about and the answer did not take is switched off and its waiting logs deleted (`WizardConsents.switchOff`); what was on already stays. The wizard opens by itself only on a fresh install, or where one of the first-run steps before it still waited, and again only from About, never from a link. Left with Back before the page **Help the keyboard get better** was answered, only that page opens at a later start. Seen and left like that on two visits, it is not asked again; nothing is switched on or off by that. The switches in Help & feedback are unchanged.

Every consent text also says what is built from the logs (#1179): a model of typing that holds only numbers and stays after the logs are deleted. Each consent's version went to 2, so a user who agreed before is asked again.

- **Anonymous typing stats** (level `anon`): every event cut to numbers, yes/no values and fixed names, among them the tools used, the style or Translate engine and both languages, character counts, picture and clip sizes, field type numbers, AI model load times, free memory, thermal status and power save. A key press is its kind (letter, space, delete, symbol...), where on the key it was touched, for how long, and for a letter its row only. A correction, pick or undo is its kind of slip, where in the word, the word's length and how many letters changed. No letter, word or field text. Each file starts with the phone maker, the Android version and the app version.
- **Also send corrected words** (level `words`), on top of the stats; the app suggests it once when the stats turn on. It adds the word or words typed and what they became, only for a correction made, an undo, a learned word taken back or fixed, or a picked suggestion, and for a correction up to 3 words the keyboard considered (the top 3 of its ranked candidates, usually including the one it chose). Each word goes only when it is all lower-case letters and among the 20,000 most frequent words of its language's built-in dictionary; any other word (a digit or @, an address, a name) goes as its length only. When any word of the event, apart from the candidates, has a capital (or the learner flags one), every word of that event goes as its length, the candidates too; a candidate with a capital goes as its length on its own. Never the words around it, the field's text, the clipboard, phrases or the app typed in (`DumpScrubber.WORD_FIELDS`, `Mode.WORDS`).

The logs go when the keyboard hides, at most once a day, only on an unmetered network, over HTTPS to the relay (`POST /v1/logs`), under a random install id that is shown under the switches. The relay stores them for 30 days and keeps no IP address; for its per-network limit it keeps a one-way code of the address, with a salt that changes daily and is deleted after two days. Turning a switch off deletes its logs not sent yet; turning the stats off also turns the corrected words off. The corrected words' consent is versioned (`RelayPrefs.logsWordsConsent`, `LogChoice.WORDS_CONSENT_VERSION`, #437): an install that turned them on under an older text records lengths only and keeps its words logs unsent until Help & feedback has asked once and the user tapped **Keep it on**; **Turn it off**, or closing the dialog, turns the switch off and deletes them. The engine-debugging script checks the logs; the developer does not read them; only around a mistake the script found does an AI agent (Claude, by Anthropic, working for the developer) look at the entries. The app makes the request itself, so this **is collection**.

If the Play build has a relay address, add:

| Category > type | Collected | Shared | Processed ephemerally | Required or optional | Purposes | Why |
|---|---|---|---|---|---|---|
| **App activity > App interactions** | Yes | No | No | **Optional** (only after the stats' consent) | **Analytics** | Anonymous typing stats: key kinds, touch points, hold times, letter rows, the kind, place and size of corrections, the tools used, the style or Translate engine and languages, character counts, picture and clip sizes and field type numbers (N7b `anon`). |
| **App activity > Other user-generated content** | Yes | No | No | **Optional** (only after the corrected words' own consent) | **Analytics** | Also send corrected words: the typed and resulting common dictionary words of corrections, undos, learned words taken back or fixed, and picks, and up to 3 candidates of a correction (N7b `words`). Declaring it is the careful answer. If the feedback form is in the build too, this type is already declared for it; add this purpose. |
| **Device or other IDs** | Yes (already declared for ML Kit; add these purposes) | No | No | **Optional** | **Analytics**, **Fraud prevention, security, and compliance** | The install id (S18): a random UUID that names each upload and keys the relay's daily limit per install (N7b). |
| **App info and performance > Diagnostics** | Yes (already declared) | No | No | **Optional** | **Analytics** | The phone maker, Android version and app version at the top of each log file, AI model load times, free memory, thermal status and power save (N7b). |

- **Shared: No.** The logs go to our relay (Cloudflare) and are read only by the developer's own script and, around a mistake, by an AI agent working for the developer; both act on the developer's instructions. They are never shared, sold or used for advertising. Anthropic is a service provider here only while the account the agent runs under does not let Anthropic train on the logs: a check before upload in [console-checklist.md](../play-listing/console-checklist.md#the-closed-test-675).
- **Deletion request:** **"Yes"**: a user can ask for the logs of an install id to be deleted before their 30 days are up, through the privacy policy's contact channel (privacy policy, "Typing logs", "Your controls"). This changes the "No" in section 1, as the feedback form does.
- **Encrypted in transit:** still **Yes** (the same https relay address as N12).
- **Prominent disclosure:** the two consent dialogs, each shown before its switch turns on and each with an explicit **Turn on** (or **Send them too**) and **Cancel** (or **No, thanks**).
- **"No analytics of our own".** The privacy policy says the app uses no advertising or analytics services of its own, while this form gives the opt-in stats the purpose **Analytics**, Google's word for "used to improve the app". They are consistent: "no analytics" means no analytics service or SDK, and the policy says next to it that the only usage data we get is what the user turns on.
- **The network address.** The relay's daily-salted code of the address is kept for two days at most and only for the per-network limit. No declaration: it is used only to stop abuse, and no data type of the form is an IP address.

### Age check before the opt-in switches (#451)

**What happens:** in a build with a relay address, **Send crash reports automatically** and both **Typing logs** switches (and Debug mode in build C) are disabled until the user answers one question, "I am 16 or older" or "I am younger", with no birth date. One age everywhere: 16, the highest GDPR art. 8 age, no rules per country (`AgeRule.minAgeFor`). Help & feedback shows a note above the switches with **Answer** (and later **Change my answer**); on the first start's wizard (#1180) the button the user agrees with says it ("I agree, I'm 16 or older"), and **I'm younger than 16** is under **Choose**. "I am younger" keeps the switches disabled and turns off any that were on, deleting their logs not sent yet. An install that had a switch on before this check keeps it until it answers; Help & feedback asks once when it next opens. Typing, the crash card's own **Report** (its own consent each time it is first used) and the feedback form (sent only on the user's tap, from a preview) are not behind the check.

- **Data safety form:** no change. The answer stays on the phone (`crash_relay.xml`, out of Android backup and backup files): it is never sent, so it is not collected.
- **Google Play Age Signals:** where Play gives an age range (some US states require it), a signal of "under 16" would force the switches off whatever was declared. The app has the hook (`PlayAgeSignal`) but reads no signal yet and has no Play dependency for it. The policy says nothing about it since 2026-12-22. Possible later work: wire the Age Signals API in the Play build, after checking where it works and what it returns, and describe it in the policy first.
- **Target audience:** consistent with 13+ and "not aimed at children" below; the age check keeps the data switches from younger users who still use the keyboard. The question names the age, so it is not a "neutral age screen" in Google's sense; that guidance is for apps aimed at children and older users together, and this one targets 13+.

### Security practices and other sections

- **Independent security review (MASA):** optional; not planned.
- **Families policy badge:** not applicable. The app is not aimed at children. The target age is **13+** (decided 2026-12-22): in Play Console, tick 13-15, 16-17 and 18 and over, and nothing younger. Google notes that 13-15 and 16-17 may count as children in some countries. The privacy policy tells users under 16 to write no personal data in the feedback form.
- **Store listing preview:** check that it shows "Data isn't shared with third parties" and "Data is encrypted in transit". In a build with the crash relay, crash logs are shared (the public issue), so the listing shows that instead of "Data isn't shared", and, with the feedback form and the typing logs, "You can request that data be deleted". With build A, "No data collected" is **not** possible.

## Build B: without ML Kit

- Without a relay address, section 1: **"Does your app collect or share any of the required user data types?" No.** The other questions then do not appear. With a relay address, the crash relay, feedback form and typing logs sections apply as for build A.
- The listing shows "No data collected" and "No data shared".
- In the privacy policy, remove only subsection 2 of "When the app uses the internet" (Google ML Kit for Translate) and the other mentions of ML Kit: the short version, "What happens to what you type", the translation packs in "What is kept on your phone", the Internet permission row, "Children" and "Your choices and rights". Keep subsection 1 (the model download), subsection 3 (fonts) and the rest.

## Build C: Debug mode kept (not recommended)

All of build A, plus the following for Debug mode's full log. Since #336 it no longer goes to GitHub with a token: in a build with a relay address it goes through the crash relay at the level `full` (N7b), the same way as the typing logs, while Debug mode is on; **Send logs now** on the Debug page sends at once, on any network. Turning Debug mode on is the consent to send it (N7a, N7b). Logs recorded before that consent are held back and never sent, and turning Debug mode off deletes its full logs not sent yet. Without a relay address Debug mode sends nothing; **Share logs** (N11) still hands a zip to an app the user picks. Recording alone (S15) stays on the phone and is not collection. The field text in each log is up to 5,000 characters (4,000 before the cursor, 1,000 after). Each item is collected, not shared (it goes to the developer's relay, read as in [Typing logs](#typing-logs-only-in-a-build-with-a-relay-address)), optional, purpose **App functionality** and **Analytics** (finding bugs):

| Category > type | Why |
|---|---|
| Messages > Other in-app messages | Field text when the keyboard closes can be chat content (N7). |
| App activity > Other user-generated content | Field text and typed words (N7). |
| App activity > App interactions | Keys, touch positions and durations, suggestions shown and picked (N7). |
| App activity > Installed apps | The package name of the app being typed in (N7). |
| App info and performance > Diagnostics | Slow-key and stall timings (N7). |
| Device or other IDs | Crash reports sent through the relay carry the install id while Debug mode is on (N12). Crash reports themselves do not go with the logs. |

Build C also needs:
- a rewritten privacy policy. The policy covers only a Play build without Debug mode; its promises that typing stays on the phone would be false in build C;
- a check that Debug mode's consent dialog (`debug_consent_text`) meets the prominent disclosure rule (see below);
- the self-updates must go in any case (see below).

## Prominent disclosure

Under Play's User Data policy, the app must show an in-app disclosure and ask for consent when it collects or uses data in a way users would not reasonably expect. The disclosure must:

- appear in the app's normal use, not only in the privacy policy, the store description or a settings menu;
- say what data is collected and how it is used or shared;
- come right before an explicit consent action. Navigating away does not count as consent, and collection may start only after consent.

| Feature | Disclosure needed? | Reasoning |
|---|---|---|
| Typing, autocorrect, learning (S1-S4) | No | On the phone only; it is what a keyboard is expected to do. |
| Clipboard history (S5) | No (nothing leaves the phone) | **Recommended anyway:** a one-time note the first time the Clipboard panel opens, because the history is on by default. |
| AI model download (N1) | No | The user taps Download, and the size and source are shown. Showing "from Hugging Face" next to the button is recommended. |
| Model catalogue and downloads (N14, N15) | No | The Models page says the list is public models from Hugging Face; each download starts on the user's tap with its size shown (a link's size and host before it starts), and its notification shows it running. |
| Language packs for the keyboard and speech models (N17) | No | Nothing is asked before a tap on **Show the languages** or, in Settings > Voice typing, **Show what can be downloaded**; the note above each button says that the list comes from the internet and that nothing about the user or their typing is sent. Each download starts on the user's tap with its size shown. |
| Translation packs (N2) | No | The user taps Download. |
| **ML Kit metrics (N3)** | **Recommended** | Users may not expect usage data to go to Google when they open a translation panel on a "nothing leaves the phone" keyboard. Today the only notice is a note in Settings > On-device AI (`packs_about`, shown by `TranslatePacksSection.kt`), which a user may never see. Since #363 it names every start path: ML Kit first starts from the Translate panel or a Download tap on that page, and after that opening the page starts it too, also on a phone whose settings were restored from a backup of a phone where it ran. ML Kit has these start paths (N3): the Translate panel, Download in Settings > On-device AI, and the pack list in Settings > On-device AI once ML Kit has run. **Recommendation:** gate both paths on one consent. When the Translate panel first opens, before `MlKitStart` runs, show a short notice with **Start** and **Not now**, and start ML Kit only after Start. Store the consent, and let the Settings pack list start ML Kit only when it is stored; without it, the list shows no packs and does not start ML Kit. Leave the consent and the `mlkit_started` flag out of backup, so that a restored phone asks again. Suggested text, in the form Google suggests ("[This app] collects/transmits [data] to enable [feature], [in what scenario]"): *"Translate uses Google ML Kit. Your text is translated on this phone and is not sent. Once you start Translate, ML Kit sends Google technical data, such as your phone model, the app version, an installation ID and the languages you use, to keep the feature working. It also runs when Settings > On-device AI lists your translation packs. Start Translate?"* |
| Fonts (N5) | No | The user picks a font; Play services fetches it. |
| Feedback form (N13) | No | The user writes the message and sends it from a preview that shows everything sent and where it goes. See [Feedback form](#feedback-form-only-in-a-build-with-a-relay-address). |
| Crash relay (N12) | **Yes, and it is there** | A one-time consent dialog before the first report goes to our relay, also before automatic sending is turned on. It lists what is sent and that what you type is never sent, in any mode, the public issue without the dump, the relay's private storage for the dump (processed automatically, then deleted, at the latest after 30 days; never in a repository), no IP address stored and 90 days in the relay's database. |
| Crash report (N6) | No, but the label must be clear | The user taps Report. GitHub receives the report when the page opens, before posting (see [Crash report links](#crash-report-links)). The card already says that Report opens GitHub and that GitHub receives the report when the page opens (`CrashCard.kt:79-83`); keep that text. |
| Typing logs (N7b) | **Yes, and it is there** | Each switch can be turned on only after the age check (16 or older, #451), and then asks first, in a dialog that says what it sends (for the corrected words: which words, and that nothing else typed goes), how and when, and who sees the logs; the switch turns on only after **Turn on** (or **Send them too**). On the first start's wizard (#1180) the page itself is that disclosure, and only its button "I agree, I'm 16 or older" turns them on; nothing is ticked beforehand. See [Typing logs](#typing-logs-only-in-a-build-with-a-relay-address). |
| Debug mode (N7, N7a, N7b, S15) | **Yes, if it stays in the Play build; a dialog is there** | Keystrokes and field text are recorded on the phone and, with a relay address, sent through the relay. Both are far outside what users expect from a keyboard. Debug mode now turns on only after a consent dialog that lists what is recorded and says that turning it on is consent to send the full log, words and text included (`debug_consent_text`); an install upgraded with Debug mode on is asked again before anything is sent. Turning it off deletes the full logs not sent yet. |
| Self-updates: dev builds (N8, N8a) and releases (N16) | Not a disclosure question | Play's policy does not allow an app from Google Play to update itself outside Play, and `REQUEST_INSTALL_PACKAGES` is a restricted permission. **Done in #180:** the Play bundle (`bundlePlay`) has neither updater (N8, N8a, N16) nor either install permission, and CI checks it. |

## Privacy policy: Play requirements checklist

From the User Data policy:

- [ ] A privacy policy link in Play Console (App content > Privacy policy).
- [x] A privacy policy link **inside the app** (Settings > About and the Help & feedback page: #172).
- [x] At a public, active URL that is not geofenced, not a PDF, and not editable by visitors. **The URL:** the GitHub file view of `privacy-policy.md` on `master`, <https://github.com/TypeGrain-SW/SmartAIKeyboard/blob/master/docs/legal/privacy-policy.md>. The app already links to it, it is public, and visitors cannot edit it. Version 1.1 has no draft marks; the page on `master` was opened without an account on 2027-01-02.
- [x] Clearly titled as a privacy policy. Names the app (Typegrain) and the developer name shown on the Play listing (TypeGrain).
- [x] Says who the developer is and how to contact them about privacy: privacy@typegrain-sw.com.
- [ ] Lists the data accessed, collected, used and shared, and with whom (ML Kit to Google; downloads from Hugging Face, Google and Google Play services; the Hugging Face model list and model downloads, with nothing personal sent except the user's own Hugging Face token when they saved one for gated models; crash reports that reach GitHub when the user opens the Report page, and become public when the user posts them; the same for the app version and phone in the **Report a bug** form; in a build with the relay, crash reports, feedback messages and the opt-in typing logs sent to our Worker, and who reads the logs).
- [ ] Describes secure handling, retention and deletion (private storage, HTTPS, clipboard expiry, delete buttons, uninstall).
- [ ] Matches these Data safety answers.
