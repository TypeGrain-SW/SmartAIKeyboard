# Google Play Data safety form: answers for the Play build

> **These are proposed answers, not a record of what was typed into Play Console.** Checked on 2026-12-26 against `master` (`1c64e481`), the privacy policy 1.0 and [Google's help page](https://support.google.com/googleplay/android-developer/answer/10787469). The closed test needs this form: only apps that are active exclusively on internal testing are exempt. The policy has changed twice since then. Version 1.1 of 1 January 2027: the part on the typing logs below was brought up to date for it (#1179), the other answers were not checked again. Version 1.2 of 2 January 2027 (#1252) changes only the part about the website, and this form is about the app.
>
> The legal reasoning is in [docs/legal/data-safety.md](../legal/data-safety.md); this page turns it into the answers to type into Play Console (App content > Data safety), for the build as it is on `master` today. Every row points to an item of the [data inventory](../legal/data-inventory.md) (N = network, S = storage).

## Which build

Two things decide the answers:

1. **#180, done:** the Play build (`./gradlew :app:bundlePlay`) leaves out Debug mode (N7, N7a, N7b level `full`, N11, S15), the development self-update (N8, N8a), the release updater and the two install permissions; CI checks its APK. The privacy policy promises it ("The Google Play version has no Debug mode and does not update itself", section 8). So the answers are P1's.
2. **The crash relay address.** `release.yml` builds the Play bundle with `-PcrashRelayUrl` from `tools/crash-relay-url.txt`, so it has the crash relay (N12), the feedback form (N13) and the two Typing logs switches (N7b levels `anon` and `words`). The tables below assume it does. Without a relay address, only the ML Kit rows stay, and the answers are those of build A in `docs/legal/data-safety.md`.

The two variants:

| Variant | What the Play build has |
|---|---|
| **P1: #180 done (recommended)** | No Debug mode, no dev updates, no release self-update, no install permissions. Relay: crash relay, feedback form, Anonymous typing stats and Also send corrected words. ML Kit Translate. |
| **P2: #180 not done** | All of P1, plus Debug mode with its full log sent through the relay, and the dev updates. **Cannot be published as it is** (see [Not a Data safety question](#not-a-data-safety-question-self-updates)). Listed only so the gap is visible. |

## Section 1: Data collection and security

| Question | P1 | P2 | Why |
|---|---|---|---|
| Does your app collect or share any of the required user data types? | **Yes** | **Yes** | ML Kit (N3); in a relay build also crash reports (N12), feedback (N13) and typing logs (N7b). |
| Is all of the user data collected by your app encrypted in transit? | **Yes** | **Yes** | ML Kit uses HTTPS (N3). The relay address must be https, or the build fails (N12); the logs and feedback go to the same address (N7b, N13). |
| Do you provide a way for users to request that their data is deleted? | **Yes** | **Yes** | Feedback can be identified by its title and day (N13); typing logs by the install id shown under the switches (N7b, privacy policy "Your controls"). Users write to privacy@typegrain-sw.com, the privacy policy's contact (decided 2026-12-22). Google also accepts automatic deletion within 90 days, which covers the typing logs (30 days) and the relay's records (90 days). |

No accounts, so Play's account-deletion link does not apply.

## Section 2: Data types

"Collected" and "Shared" follow Google's definitions, summarised in `docs/legal/data-safety.md`. All rows are **not processed ephemerally** and **optional**.

### P1: #180 done

| Category > type | Collected | Shared | Purposes | Source |
|---|---|---|---|---|
| **App activity > App interactions** | Yes | No | Analytics | Anonymous typing stats (N7b `anon`): key class, touch point, hold time, the row of a letter key, correction kinds, positions and counts, the tools used, the style or Translate engine and languages, character counts, picture and clip sizes, field type numbers. No letters or words. Off until the user turns it on after a consent dialog. |
| **App activity > Other user-generated content** | Yes | No | Analytics; App functionality | Two sources: (1) **Also send corrected words** (N7b `words`): the typed word or words and the result, and up to 3 candidates of a correction, only common lower-case dictionary words, only for corrections, undos, learned words taken back or fixed, and picks. Off by default, after its own consent. (2) The feedback form's title and text (N13), sent only when the user taps Send in the preview; in a report of an AI result (#676), also the result's text if the user switches it on. |
| **Personal info > Email address** | Yes | No | App functionality | The feedback form's optional contact field (N13). |
| **Personal info > User IDs** | Yes | No | App functionality | A GitHub name in the same contact field (N13): an account name. |
| **Messages > Other in-app messages** | Yes | No | App functionality | The AI's text in a report of an AI result, only when the user switches it on (N13, #676): it can repeat parts of a message. |
| **App info and performance > Crash logs** | Yes | **Yes** | App functionality; Analytics | Crash relay (N12): the stack, app version and phone go to a **public** GitHub issue, which is sharing (decision of 2026-12-11 in `docs/legal/data-safety.md`). The dump stays private. |
| **App info and performance > Diagnostics** | Yes | **Yes** (ML Kit to Google) | App functionality; Analytics | ML Kit metrics (N3); the crash dump (N12, S14); AI model load times, free memory, thermal status and power save in the typing stats (N7b); the phone maker, Android version and app version at the top of each typing-log file (N7b); the bug form's device line (N13). |
| **Device or other IDs** | Yes | **Yes** (ML Kit to Google) | Analytics; Fraud prevention, security, and compliance | ML Kit's installation id (N3, Analytics); the typing-log **install id** (N7b, S18), a random number that names each log upload and keys the relay's daily cap (Analytics; Fraud prevention); the feedback form's random id (N13, Fraud prevention). |

Not declared, as in `docs/legal/data-safety.md` § "Declared as not collected": typed text, **except** the common corrected words that the opt-in **Also send corrected words** sends (declared above under Other user-generated content; `DumpScrubber.WORD_FIELDS` at `Mode.WORDS`), the learned words and personal model, clipboard history, text given to the on-device AI or to Translate, the background photo, the user's own key sounds and the microphone recording they are cut from (S28), dictated text (N18), copied pictures (S5), the key names that lens mode hands to the phone's text-to-speech engine (S29), downloads of models, packs and fonts, and the settings in Android's own backup. All of them stay on the phone or are downloads the user starts.

**The microphone and voice typing (#53). Changed: tick Audio > Voice or sound recordings** once a build with voice typing is uploaded.

- **Collected: yes.** Google counts "transmitting data from your app off a user's device", also when it goes to a third party and not to us. With **Only on this phone** turned off, the phone's speech service may send the voice to its servers. That the user has to turn it on makes it optional, not absent.
- **Shared: yes.** Google counts handing data to another app on the phone as sharing too. It exempts a user-initiated action, or a prominent disclosure with consent, and voice typing has both. But the help page does not say whether that covers a speech service, so the careful answer is yes. **The developer decides.**
- **Processed ephemerally: no.** We cannot promise what the speech service keeps.
- **Optional.** Off until the user agrees; the keyboard works without it.
- **Purpose:** App functionality.

My sounds (#542) alone would not need this: its recording stays in memory on the phone, and data "only processed locally on the user's device and not sent off device" is not collected. (Google's [help page](https://support.google.com/googleplay/android-developer/answer/10787469), read 2026-12-29.)

**Both typing-log levels are opt-in, with a prominent disclosure (#455), which also says that a model of typing, numbers only, is built from the logs and stays after they are deleted (#1179).** `anon` (Anonymous typing stats) and `words` (Also send corrected words, on top of `anon`) are off on a fresh install, and can be turned on only after the user says they are 16 or older (#451). They are offered in two places: the switches in Settings > Help & feedback > Typing logs, and the page "Help the keyboard get better" of the first start's wizard (#1180), together with automatic crash reports. The page says what each of the three sends and never sends, who sees it and for how long, before its buttons; "All details" shows the switches' full texts (`crash_relay_consent_text`, `logs_stats_consent_text`, `logs_words_consent_text`). "I agree, I'm 16 or older" turns all three on; "Choose" shows three boxes, none ticked, and turns on only the ticked ones. They write the same prefs, consent versions and age answer as the switches, and nothing is recorded or sent until the user agrees. "Not now", Back or leaving turns nothing on. The wizard opens by itself only on a first start, and again from About. Left with Back before that page was answered, only that page opens at a later start. Seen and left like that on two visits, it is not asked again; nothing is switched on or off by that. It is in the Play build too; Debug mode's full log (level `full`) is not (#180).

**Shared: Yes for what ML Kit sends.** Google uses ML Kit's metrics to maintain and improve ML Kit, so we do not count it as a service provider here: the careful answer (`docs/legal/data-safety.md`).

**Shared: No for the typing logs and feedback.** They go to the developer's relay (Cloudflare) and private repository (GitHub), which act as service providers. Only the automated engine-debugging script and, around a mistake it found, an AI agent (Claude, by Anthropic, working for the developer) look at the logs, per the privacy policy. Anthropic counts as a service provider only while the account does not let it train on the logs ([check before upload](console-checklist.md#the-closed-test-675)).

**"No analytics of our own".** The privacy policy and the listings say this, meaning no analytics service or SDK. The form still gives the opt-in typing stats the purpose **Analytics**, because that is Google's word for "used to improve the app". The policy says next to it that the only usage data we get is what the user turns on.

**The network address.** The relay keeps no IP address; for its per-network cap it keeps a one-way code of the address, made with a salt that changes daily and is deleted after two days (N7b). No declaration: it only stops abuse, and the form has no type for an IP address.

### P2: #180 not done

Everything in P1, plus Debug mode's full log through the relay (N7b level `full`, holding the N7a log). It is collected, not shared, optional, purpose App functionality and Analytics:

| Category > type | Added because |
|---|---|
| **Messages > Other in-app messages** | The field text when the keyboard closes (up to 5,000 characters) can be chat content (N7). |
| **App activity > Other user-generated content** | Field text and every typed word (N7). Already declared in P1, but now for all text, not only common corrected words. |
| **App activity > App interactions** | Every key, with the letter, and the suggestions shown and picked (N7). Already declared in P1. |
| **App activity > Installed apps** | The package name of the app being typed in (N7). |
| **App info and performance > Diagnostics** | Slow-key and stall timings (N7). Already declared. |
| **Device or other IDs** | Crash reports carry the install id in Debug mode (N12). Already declared. |

P2 also needs a rewritten privacy policy (section 8 would be false) and a prominent disclosure that covers the recording and the upload; see `docs/legal/data-safety.md` § Build C.

## Not a Data safety question: self-updates

Whatever the form says, Play's Device and Network Abuse policy does not let an app from Play update itself from another source, and `REQUEST_INSTALL_PACKAGES` is a restricted permission that this app has no allowed use for. Three code paths do it in the debug and release builds; #180 leaves all three out of the Play build (`bundlePlay`), whose code is checked by CI (`tools/check_play_build.py`):

| Path | Gate | In the Play build |
|---|---|---|
| Dev updates from GitHub (N8) | A saved GitHub token | Not compiled; both install permissions removed (`tools:node="remove"` in `app/src/play/AndroidManifest.xml`). |
| Dev builds through the relay (N8a) | Debug mode, in a build signed with the dev key | Not compiled (#180). |
| **Release updates from GitHub Releases (#335)** | `BuildConfig.RELEASE_UPDATES`, **true** in every release build unless it is built with `-PreleaseUpdates=false` (`app/build.gradle.kts`) | Not compiled, and `RELEASE_UPDATES` is false (#180). In the data inventory as N16: it asks `api.github.com/repos/TypeGrain-SW/SmartAIKeyboard/releases` once a day and downloads the APK and its checksum (`update/ReleaseUpdates.kt`). |

## Gaps found in docs/legal

The five gaps listed here on 2026-12-12 are closed: `data-safety.md` covers the typing logs, the install id with every upload, Build C's path through the relay and the deletion answer "Yes", and `data-inventory.md` has the release updater (N16). What the check of 2026-12-22 found is in the inventory's [findings 10 to 13](../legal/data-inventory.md#5-findings-to-act-on-before-release).

## Store listing preview to expect

With P1: **"Data is encrypted in transit"**, **"You can request that data be deleted"**, and "Data shared" entries for crash logs (the public issue) and for ML Kit's diagnostics and IDs. "No data collected" and "No data shared" are not possible while the build has ML Kit and the crash relay.
