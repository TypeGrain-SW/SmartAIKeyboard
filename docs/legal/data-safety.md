# Google Play Data safety: draft answers

> **Draft, to be reviewed by a lawyer before release.**

These are draft answers for the **Data safety** form in Play Console (App content > Data safety). Each answer points to an item in the [data inventory](data-inventory.md) (N = network, S = storage). The answers must match the [privacy policy](privacy-policy.md). Google checks that they do.

Sources read on 2026-12-10:
- Play Console Help, [Provide information for Google Play's Data safety section](https://support.google.com/googleplay/android-developer/answer/10787469);
- Play Policy Center, [User Data](https://support.google.com/googleplay/android-developer/answer/10144311);
- Google, [ML Kit data disclosure](https://developers.google.com/ml-kit/android-data-disclosure) and [ML Kit Terms & Privacy](https://developers.google.com/ml-kit/terms).

Google's help page is the reference. Re-read it before submitting, because the form changes.

## The rules that decide the answers

Summarised from Google's Data safety help page:

- **Collected** means sent off the user's device by the app. Data that is only processed on the device is not collected and is not declared.
- **Shared** means passed to a third party. A transfer the user starts and expects (for example, the user chooses to post something) is not counted as sharing. Neither is a transfer to a service provider that works on the developer's instructions.
- **Libraries count.** What an SDK in the app collects or shares must be declared as if the app did it. That includes ML Kit.
- **Every app fills in the form,** even one that collects nothing, and every app needs a privacy policy.

## Which build the answers are for

The answers depend on two open decisions (see [inventory § 5](data-inventory.md#5-findings-to-act-on-before-release)):

| Build | Debug mode and dev updates | ML Kit Translate | Result |
|---|---|---|---|
| **A (recommended, built)** | Removed from the Play build | Included | Collects two data types, through ML Kit only |
| B | Removed | Not included | Collects nothing |
| C | Kept | Included | Collects typing data as well. Needs a prominent disclosure with consent. **Not recommended.** |

The main answers below are for **build A**. The sections after them list what changes for B and C.

Build A is the one the project makes (#180): the `play` build type, `./gradlew :app:bundlePlay`, which release.yml builds for every release tag with the crash relay's address. It does not compile Debug mode, the development updater (#338) or the GitHub release updater (#335), and its manifest has neither install permission; CI checks each Play APK for them (`tools/check_play_build.py`). The "Help make Typegrain better" typing logs (#336) stay in it, off until the user turns them on, so the relay additions below apply. The other builds are not for Google Play:

| Build | Gradle | Debug mode and dev updates | Release updater | Install permissions | Where it goes |
|---|---|---|---|---|---|
| Play | `bundlePlay` / `assemblePlay` | Not in the build | Not in the build | None | Google Play |
| Release | `assembleRelease` | In the build, off by default | On | Both | GitHub Releases |
| Dev | `assembleDebug` | In the build, off by default | Off | Both | Testers (dev builds) |

## Answers for build A

### Section 1: Data collection and security

| Question | Answer | Why |
|---|---|---|
| Does your app collect or share any of the required user data types? | **Yes** | ML Kit sends Google an installation identifier and diagnostics (N3). Nothing else leaves the phone as user data. |
| Is all of the user data collected by your app encrypted in transit? | **Yes** | Google says ML Kit uses HTTPS (N3). All of the app's own connections are HTTPS (N1, N2, N14, N15: the model catalogue and downloads refuse any other link, also after a redirect). |
| Do you provide a way for users to request that their data is deleted? | **No** | We hold no user data. The ML Kit data is held by Google, and the app cannot delete it. The app has no accounts, so Play's account-deletion URL rule does not apply. What the app keeps on the phone can be deleted in the app (S1-S17), but the form asks about collected data. `[Lawyer: confirm "No" over a "Yes" that points users to Google.]` |

### Section 2: Data types

Declare only these two:

| Category > type | Collected | Shared | Processed ephemerally | Required or optional | Purposes | Why |
|---|---|---|---|---|---|---|
| **Device or other IDs** | Yes | No | No | **Optional** (only after the user opens Translate or downloads a pack) | **Analytics** | ML Kit sends a per-installation identifier, and Translate uses Firebase installations (N3). Google's definition of this type names the Firebase installation ID as an example. |
| **App info and performance > Diagnostics** | Yes | No | No | **Optional** | **Analytics** | ML Kit sends performance metrics, error codes, API configuration, event types, device model and OS version, and the languages used (N3). Google says this is "used for diagnostics and usage analytics". |

**Why "Shared: No"?** The app sends nothing to Google; the ML Kit library inside it does. Google's disclosure says ML Kit "does not transfer this data to third-parties", and Google receives it as the SDK provider. The ML Kit Terms say Google uses the metrics to maintain and improve ML Kit. `[Lawyer: decide whether that makes Google a third party that receives the data. If so, mark both types as Shared, purpose Analytics.]`

**Optional, not required:** the keyboard works fully without Translate. ML Kit starts first when the user opens the Translate panel, or taps Download for a language in Settings > On-device AI. After that, opening Settings > On-device AI starts it too, because that page shows which packs are on the phone (N3). On a phone restored from backup, the Settings page can start it before Translate is opened there.

### Declared as not collected, and why

| Data | Why it is not declared |
|---|---|
| Typed text, words, corrections, personal model, per-app languages (S1-S4) | Processed and stored only on the phone. |
| Clipboard history (S5, S6) | Only on the phone, and left out of backup. |
| Text given to the on-device AI or to ML Kit translation (S10, N2) | Processed on the phone. Google says ML Kit does not send input or output to Google. |
| Background photo (S13) | Only on the phone. The app gets only the one photo the user picks, through Android's photo picker. |
| Crash reports (S14, N6) | Kept on the phone, and the app makes no network request with them (Build A has no Debug mode. In build C, Debug mode uploads them with its logs, N7; see [Build C](#build-c-debug-mode-kept-not-recommended)). But tapping Report hands the report to the browser inside a GitHub URL, so GitHub receives it as soon as the page opens, before the user posts anything. Whether that is collection or sharing is a separate question with its own reasoning: see [Crash report links](#crash-report-links). It is an open point for the lawyer, not a settled "not collected". In a build with the crash relay (N12), reports sent through it are collected: see [Crash relay](#crash-relay-only-in-a-build-with-a-relay-address). |
| Help & feedback links (N10) | In a build without the relay (in one with it, the rows open the form instead: see [Feedback form](#feedback-form-only-in-a-build-with-a-relay-address); its **Open on GitHub** works as described here). The user's browser opens a GitHub page; the app makes no network request. Only **Report a bug** carries data: the app version and the phone maker, model and Android version, in the URL, so GitHub receives them when the page opens. Same reasoning as [Crash report links](#crash-report-links), with less data and no crash log. |
| AI model download (N1) | A file download that the user starts. No user data is sent; Hugging Face sees only what any web server sees. |
| Model catalogue and model downloads (N14, N15, #327) | Requests to `huggingface.co` (and, for a pasted link, its own https host) for the public list of models, a model's files, and the files the user taps Download for. The requests are fixed or name only the model; no user data is sent. The optional Hugging Face token (S23) is the user's own credential for Hugging Face, sent only to `huggingface.co` to open gated models, never to us; it is not user data the developer collects. |
| Translation pack download (N2) | A download that the user starts. The ML Kit metrics around it are declared above. |
| Fonts (N5) | Google Play services, another app on the phone, fetches them. Our app sends it only a font name. |
| Settings in Android backup (S7, S8) | The system backs them up into the user's own Google account. The developer has no access. |

### Crash report links

**What happens (N6):** the Report button hands the user's browser a `github.com/.../issues/new?...` URL. The crash report is in that URL: crash kind, time, app version, phone maker, model and Android version, process name and stack trace, with no exception messages and no typed text. **GitHub receives the report as soon as the browser loads the page,** even if the user closes it without posting. Posting is the step that publishes it as a public issue.

The two questions in the form are separate, and each needs its own reasoning. The sharing exemption below answers only the sharing question; it says nothing about collection.

**1. Is it collected?** Google: "'Collect' means transmitting data from your app off a user's device." Google lists no exemption from collection for user-initiated transfers, and its help page does not mention data that the app hands to a browser.
- **For "not collected":** the app makes no network request. The browser, another app, sends the report, and it goes to GitHub, not to us. We receive nothing unless the user posts the issue.
- **Against:** the app builds the URL with the report in it and opens it, so the report leaves the phone as a direct result of the app's action. A reviewer could count that as transmission "from your app".
- **Our reading:** probably not collected, because the app does not transmit it and we do not receive it. This rests on the definition of collection only. It is not settled. `[Lawyer: decide.]`

**2. Is it shared?** Google's sharing definition covers "transferring user data from your app to another app directly on the device", and the browser is another app. So handing the report to the browser is sharing unless an exemption applies. Google exempts a transfer when "the user reasonably expects the data to be shared". Tapping **Report** is a specific user action. The crash card says, before the tap: *"Report opens GitHub in your browser with this report filled in. GitHub receives it when the page opens; it becomes public only if you post it. Copy shares it without opening GitHub."* (`[crash-reports] CrashCard.kt:79-83`). With that text, the user can reasonably expect GitHub to receive the report.

**Answers:**
- **Proposed:** do not declare it, on the two readings above. Keep the card text as it is; it is what makes the sharing exemption hold.
- **Conservative alternative** `[lawyer]`: declare **App info and performance > Crash logs** as **Shared** (with GitHub), **Optional**, purpose **App functionality**. If the lawyer also counts it as collected, mark it **Collected** too.
- **Alternative that removes the question:** open an empty issue form and copy the report to the clipboard, so that nothing reaches GitHub until the user pastes and posts it. The card's **Copy** button already does the copy part.

### Crash relay (only in a build with a relay address)

**What happens (N12):** in a build made with `-PcrashRelayUrl` (the release build passes `-PcrashRelayUrl=https://crash-relay.typegrain.workers.dev/v1/crash`), **Report** on the crash card sends the crash to our own Cloudflare Worker after a one-time consent, and **Send crash reports automatically** (off by default, same consent) sends new crashes at the next start. The app makes the request itself, so this **is collection**. The Worker keeps reports for 90 days, opens a public GitHub issue (stack, app version, phone; never the dump), and keeps the dump privately in its own storage (Cloudflare R2), never in a GitHub or other git repository (#257); there the developer's automatic check processes each dump soon after it arrives and deletes it once processed, and the relay deletes any dump 30 days after it arrived in any case. It stores no IP address. A dump never holds typed text, in any mode: the app takes every word out of it before it is kept or sent (`DumpScrubber`, S14). Without a relay address (the default build), none of this exists, and the answers above stand unchanged.

If the Play build has a relay address, add:

| Category > type | Collected | Shared | Processed ephemerally | Required or optional | Purposes | Why |
|---|---|---|---|---|---|---|
| **App info and performance > Crash logs** | Yes | **Yes**: the stack, the app version and the phone model are shared publicly as a GitHub issue; the dump is not | No | **Optional** (the user taps Report after a consent, or turns automatic sending on) | **App functionality**, **Analytics** | Kind, time, process, stack with class and method names (N12). The public issue counts as sharing (decision 2026-12-11): it is published to everyone, not only used by us. |
| **App info and performance > Diagnostics** | Yes (already declared for ML Kit; add this purpose) | No | No | **Optional** | **App functionality**, **Analytics** | The dump: memory, thermal status, uptime, keyboard language, last tool, Debug mode and incognito on or off; the phone maker, model and Android version and the app version (N12, S14). |

- **Device or other IDs** does not change for build A: the install id goes only while Debug mode is on, and build A has no Debug mode. In build C, the install id goes with relay reports too.
- **Encrypted in transit:** still **Yes** (HTTPS only; the build refuses a non-https relay address).
- **Deletion request:** answer **"No"**: users cannot request deletion because nothing identifies them, and the data is deleted automatically. Reports carry no identity (the install id goes only in Debug mode, which the Play build does not have); the relay's D1 records are deleted after 90 days, and dumps (in the relay's R2 storage only) once processed, and at most 30 days after they arrived. The public issue stays, but it holds no personal data (stack, app version, phone model). `[Lawyer: confirm this "No" with automatic deletion, and that a public issue with no personal data may stay.]`
- **Prominent disclosure:** the consent dialog before the first send (`crash_relay_consent_text`) says what is sent, what is never sent, where it goes and for how long. Sending starts only after **Send** or **Turn on**.

### Feedback form (only in a build with a relay address)

**What happens (N13, S21):** in the same builds as the crash relay, the four feedback rows open a form in the app. When the user taps **Send** in its preview, the app posts the message to our Worker (`/v1/feedback`), which files it as an issue in the developer's **private** GitHub repository. The app makes the request itself, so this **is collection**. It holds what the user wrote (kind, title, text), a contact only if the user wrote one, for a bug the app version, phone maker, model and Android version unless the user switched them off, and the form's own random id (used only for the relay's limit of 5 messages per phone per day). The Worker stores no IP address, drops the message from its database once the issue is filed, and deletes the remaining record, the message's random id included, 90 days after it arrived. A message the app could not send is kept on the phone for at most 30 days from the first Send, then deleted unsent. Without a relay address, the rows open GitHub as in N10, and nothing here applies.

If the Play build has a relay address, add:

| Category > type | Collected | Shared | Processed ephemerally | Required or optional | Purposes | Why |
|---|---|---|---|---|---|---|
| **App activity > Other user-generated content** | Yes | No | No | **Optional** (only when the user writes a message and taps Send) | **App functionality** | The title and text of the message (N13): the user's own feedback to the developer. |
| **Personal info > Email address** | Yes | No | No | **Optional** (the contact field is optional and may be empty) | **App functionality** (to answer the message) | The contact field takes a GitHub name or an e-mail address (N13). `[Lawyer: also declare **Personal info > Other info** for a GitHub name, or is Email address enough?]` |
| **Device or other IDs** | Yes (already declared for ML Kit; add this purpose) | No | No | **Optional** | **Fraud prevention, security, and compliance** | The form's random id, the relay's per-phone daily limit key (N13, S21). It is not the issue and is never shown to anyone. |
| **App info and performance > Diagnostics** | Yes (already declared) | No | No | **Optional** | **App functionality** | For a bug with the switch on: the app version, the phone maker and model, and the Android version (N13). |

- **Shared: No.** The message goes to our Worker and into the developer's own private repository; GitHub stores it as our service provider. Nothing is published. If the developer later copies a bug or idea to the public project by hand, that is the developer's own text, without the contact.
- **Deletion request:** feedback is the one thing users can identify (by its title and day), so the answer for a build with the form is **"Yes"**: users ask through the privacy policy's contact channel. `[Lawyer: confirm; this changes the "No" in section 1 and under Crash relay. It needs the private contact channel decided in the privacy policy.]`
- **Encrypted in transit:** still **Yes** (HTTPS only, the same address check as the crash relay).
- **Prominent disclosure:** not needed beyond what is there: the user writes the message and sends it from a preview that shows every field, the form's id included (only the message's own random id, made at Send so the relay does not file a retry twice, is not shown), and says that it goes privately to the developer (`feedback_preview_private`, `feedback_preview_id`). The form also says that the keyboard does not learn from its fields and that Debug mode does not record them (`feedback_form_privacy`).

### Security practices and other sections

- **Independent security review (MASA):** optional; not planned.
- **Families policy badge:** not applicable. The app is not aimed at children. The target audience in Play Console should be 13+ or 18+ `[decide]`.
- **Store listing preview:** check that it shows "Data isn't shared with third parties" and "Data is encrypted in transit". In a build with the crash relay, crash logs are shared (the public issue), so the listing shows that instead of "Data isn't shared". With build A, "No data collected" is **not** possible.

## Build B: without ML Kit

- Section 1: **"Does your app collect or share any of the required user data types?" No.** The other questions then do not appear.
- The listing shows "No data collected" and "No data shared".
- In the privacy policy, remove only subsection 2 of "When the app uses the internet" (Google ML Kit for Translate) and the other mentions of ML Kit: the short version, "What happens to what you type", the translation packs in "What is kept on your phone", the Internet permission row, "Children" and "Your choices and rights". Keep subsection 1 (the model download), subsection 3 (fonts) and the rest.

## Build C: Debug mode kept (not recommended)

All of build A, plus the following for the Debug mode upload (N7). Recording alone (S15) stays on the phone and is not collection. The upload is collection, and it sends everything recorded since Debug mode was turned on, including logs written before the token was saved. **Send logs** uploads them even with Debug mode off, as long as a token is saved. The field text in each log is up to 5,000 characters (4,000 before the cursor, 1,000 after). Each item is collected, not shared (it goes to the developer's own repository), optional, purpose **App functionality** and **Analytics** (finding bugs):

| Category > type | Why |
|---|---|
| Messages > Other in-app messages | Field text when the keyboard closes can be chat content (N7). |
| App activity > Other user-generated content | Field text and typed words (N7). |
| App activity > App interactions | Keys, touch positions and durations, suggestions shown and picked (N7). |
| App activity > Other actions, or Installed apps `[lawyer: choose]` | The package name of the app being typed in (N7). |
| App info and performance > Crash logs | Crash reports in Debug mode (`[crash-reports]` N7). |
| App info and performance > Diagnostics | Slow-key and stall timings (N7). |

Build C also needs:
- a rewritten privacy policy. The current draft covers only a Play build without Debug mode; its promises that typing stays on the phone would be false in build C;
- a **prominent disclosure and consent** screen before Debug mode starts (see below);
- the self-update must go in any case (see below).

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
| Translation packs (N2) | No | The user taps Download. |
| **ML Kit metrics (N3)** | **Recommended** | Users may not expect usage data to go to Google when they open a translation panel on a "nothing leaves the phone" keyboard. Today the only notice is a note in Settings > On-device AI (`TranslatePacksSection.kt:44-48`), which a user may never see, and which also says, wrongly, that ML Kit starts only from the panel. ML Kit has two start paths (N3): the Translate panel, and the pack list in Settings > On-device AI once Translate was used. **Recommendation:** gate both paths on one consent. When the Translate panel first opens, before `MlKitStart` runs, show a short notice with **Start** and **Not now**, and start ML Kit only after Start. Store the consent, and let the Settings pack list start ML Kit only when it is stored; without it, the list shows no packs and does not start ML Kit. Leave the consent and the `mlkit_started` flag out of backup, so that a restored phone asks again. Suggested text, in the form Google suggests ("[This app] collects/transmits [data] to enable [feature], [in what scenario]"): *"Translate uses Google ML Kit. Your text is translated on this phone and is not sent. Once you start Translate, ML Kit sends Google technical data, such as your phone model, the app version, an installation ID and the languages you use, to keep the feature working. It also runs when Settings > On-device AI lists your translation packs. Start Translate?"* |
| Fonts (N5) | No | The user picks a font; Play services fetches it. |
| Feedback form (N13) | No | The user writes the message and sends it from a preview that shows everything sent and where it goes. See [Feedback form](#feedback-form-only-in-a-build-with-a-relay-address). |
| Crash relay (N12) | **Yes, and it is there** | A one-time consent dialog before the first report goes to our relay, also before automatic sending is turned on. It lists what is sent and that what you type is never sent, in any mode, the public issue without the dump, the relay's private storage for the dump (processed automatically, then deleted, at the latest after 30 days; never in a repository), no IP address stored and 90 days in the relay's database. |
| Crash report (N6) | No, but the label must be clear | The user taps Report. GitHub receives the report when the page opens, before posting (see [Crash report links](#crash-report-links)). The card already says that Report opens GitHub and that GitHub receives the report when the page opens (`CrashCard.kt:79-83`); keep that text. |
| Debug mode (N7, S15) | **Yes, if it stays in the Play build** | Keystrokes and field text are recorded on the phone as soon as Debug mode is on, and are uploaded once a token is saved, including what was recorded earlier. **Send logs** uploads them even with Debug mode off. Both are far outside what users expect from a keyboard. It would need a full-screen disclosure with an explicit "I agree" before Debug mode turns on, covering both the recording and the upload. The current note on the Debug page is not enough. Turning Debug mode off should also delete the unsent logs; today it does not. |
| Dev-build self-update (N8) | Not a disclosure question | Play's policy does not allow an app from Google Play to update itself outside Play, and `REQUEST_INSTALL_PACKAGES` is a restricted permission. **Remove the updater and both permissions from the Play build.** |

## Privacy policy: Play requirements checklist

From the User Data policy:

- [ ] A privacy policy link in Play Console (App content > Privacy policy).
- [ ] A privacy policy link **inside the app** (Settings > About and the Help & feedback page: #172).
- [ ] At a public, active URL that is not geofenced, not a PDF, and not editable by visitors. Options: GitHub Pages for `docs/legal/`, or the GitHub file view of `privacy-policy.md` on `master` (public, read-only for visitors). `[DECISION: which URL.]`
- [ ] Clearly titled as a privacy policy. Names the app (Typegrain) and the developer name shown on the Play listing.
- [ ] Says who the developer is and how to contact them about privacy. `[DECISION: contact channel; GitHub issues are public.]`
- [ ] Lists the data accessed, collected, used and shared, and with whom (ML Kit to Google; downloads from Hugging Face, Google and Google Play services; the Hugging Face model list and model downloads, with nothing personal sent; crash reports that reach GitHub when the user opens the Report page, and become public when the user posts them; the same for the app version and phone in the **Report a bug** form; in a build with the relay, crash reports and feedback messages sent to our Worker).
- [ ] Describes secure handling, retention and deletion (private storage, HTTPS, clipboard expiry, delete buttons, uninstall).
- [ ] Matches these Data safety answers.
