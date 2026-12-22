# Play Console checklist

> **Draft for review (#63, #675). Nothing is submitted.** Each rule below with a link to support.google.com was read again on 2026-12-22; the others are from the reading of 2026-12-12. What Play Console asks for before Typegrain can be published, with a proposed answer for each and what is still open. Check every item against Play Console itself before filling it in: the forms change.

`[DECISION]` marks a choice for the maintainer. The first app on this account goes through a closed test (#675): what must be done before its first upload is in [The closed test](#the-closed-test-675). `[lawyer]` marks one for the lawyer review of `docs/legal/`.

## Before the first upload

| Item | Status | Notes |
|---|---|---|
| **#180: a Play build without Debug mode and self-updates** | Done (#180) | The `play` build type: the release build without Debug mode, the dev updates (N8, N8a), the release updater of #335, `REQUEST_INSTALL_PACKAGES` and `UPDATE_PACKAGES_WITHOUT_USER_ACTION`. Their code is in `app/src/full`, which only the debug and release builds compile; `app/src/play` has the Play build's stand-in and the manifest that removes both permissions (`tools:node="remove"`). The "Help make Typegrain better" typing logs (#336) stay. CI's **Play build** job runs its unit tests and lint and fails when its APK has either permission or any class of `app/src/full` (`tools/check_play_build.py`, checked against the debug APK too). See [data-safety-form.md](data-safety-form.md#not-a-data-safety-question-self-updates). |
| **Android App Bundle (AAB)** | Built by release.yml | `./gradlew :app:bundlePlay` makes `app/build/outputs/bundle/play/app-play.aab`. For every release tag, `release.yml` builds it with the tag's version, the crash relay address and the release key, checks its APK, and keeps the bundle as the workflow artifact `Typegrain-<version>-play` (30 days) to upload to Play by hand. The GitHub release itself still has only the release APK. Upload only this bundle to Play, never `app-release.apk` or a dev build. |
| **Play App Signing** | Decided (#454): our own key | Play App Signing with **our own app signing key** ("use my own key", option b): `tools/make_signing_key.ps1` makes it (RSA 4096, 30 years) outside the repository and sets the secrets `SIGNING_KEYSTORE_FILE`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS` and `SIGNING_KEY_PASSWORD` in the environment `release` (see [the move to the new app id](#the-move-to-the-new-app-id-456-the-order-of-steps)); `release.yml` signs both the GitHub release APK and the Play bundle with it. When the app is created in Play Console: App signing > export and upload the key from the keystore with Google's PEPK tool (the script prints the exact command), then delete the PEPK output. A separate upload key is optional. Because Play signs with the same key, a GitHub install and a Play install update each other. |
| **16 KB memory page size** | OK, checked 2026-12-15 | Play requires apps with native code that target Android 15+ to support 16 KB pages. Checked on `app-play.aab` and `app-play-unsigned.apk` from `:app:bundlePlay :app:assemblePlay` (master `cb685802`) by reading every `lib/**/*.so` program header (`llvm-readelf -l`): every 64-bit library (arm64-v8a: `libllama`, `libggml*`, `libtypegrain_llm`, ML Kit's `libtranslate_jni` and `liblanguage_id_l2c_jni`; x86_64: ML Kit's two and `libtypegrain_noabi`) has every LOAD segment aligned to 16 KB (`0x4000`). Below 16 KB, all outside the rule: ML Kit's 32-bit armeabi-v7a and x86 libraries (16 KB devices are 64-bit only), and `libggml-htp-v73/75/79/81/85.so` (4 KB): Hexagon DSP code (32-bit ELF, machine Qualcomm Hexagon), loaded onto the NPU by path, never by Android's linker. If Play's check flags those anyway, link them with `-Wl,-z,max-page-size=16384` in `native/llm/build.sh` and publish a new `native-llm` release. The libraries are compressed and extracted on install (`jniLibs.useLegacyPackaging = true`, #131), so zip alignment does not apply: `zipalign -c -P 16 -v 4` passes, each `.so` "OK - compressed". |
| **Target API level** | OK | `targetSdk` 36. |
| **applicationId** | Decided (#454): `com.typegrain.keyboard` | Set for every build type in `app/build.gradle.kts`; Play fixes it at the first upload. The Kotlin packages and `namespace` keep `com.github.dm17ryk.smartaikeyboard`: only the installed id changed. Installs of the old id (GitHub and dev builds) move to the new one with the bridge release of #456. |
| **App signing key backup** | `[DECISION: where]` | The keystore and its password in two places besides GitHub's secrets, one of them offline (a USB stick in a drawer, a password manager entry with the file attached). Without it no GitHub release can ever update the installed app again. Never in the repository, a chat, an issue or a log. |
| **Developer account** | Decided: personal; being verified by Google (2026-12-22) | Developer name: **TypeGrain**. A personal account created after 13 November 2023 must run a closed test before production: see [The closed test](#the-closed-test-675). |
| **Version code** | Watch it | Play takes each version code once. `release.yml` makes it from the tag's `major*10000 + minor*100 + patch`, so a suffix does not count: `v0.2.0-beta.1` and `v0.2.0` have the same code. Raise the patch number for every upload during the test. |

## The closed test (#675)

Rules from Play Console Help, read on 2026-12-22: [testing requirements](https://support.google.com/googleplay/android-developer/answer/14151465), [set up a test](https://support.google.com/googleplay/android-developer/answer/9845334).

- **12 testers, 14 days.** At least 12 testers must be opted in, continuously, for the last 14 days. Someone who leaves early does not count, and after coming back their 14 days start again. Invite more than 12.
- **Who can join.** Each tester needs a Google account. List them by e-mail address or through a Google Group (a group's members must join the group before they opt in). Keep the list in Play Console or the group only, never in this repository.
- **The link.** It shows only once the test is published, and can take several hours to work. Each later change can take hours too.
- **Feedback.** Play asks for a feedback URL or e-mail address and shows it to testers: typegrainsw@gmail.com. Testers cannot leave public reviews on a test version, and their feedback does not change the rating.
- **The guide for testers:** [closed-test-guide.md](closed-test-guide.md), in English, Russian and Hebrew.
- **Languages.** The test starts with English, Russian and Hebrew (decided 2026-12-22). The public release waits for all languages (#476).
- **Keep notes for the application for production.** It asks how easy it was to find testers, whether they used all the features and used the app as real users would, what feedback came and how it was collected, what was changed because of it, and why the app is ready.

**Before the first upload:**

- [ ] The account is verified by Google.
- [ ] Steps 1 to 5 of [the move](#the-move-to-the-new-app-id-456-the-order-of-steps) are done: the new key is made and backed up, the secrets and variables are set.
- [ ] A `v*` tag was built by `release.yml`, and its `Typegrain-<version>-play` artifact is downloaded within 30 days. That tag also publishes a GitHub release of the new app id.
- [ ] The privacy policy is final at its URL: no draft heading and no marks in square brackets.
- [ ] The rows still marked below are answered, first of all the content rating and the "Rude jokes" sounds.
- [ ] The listing, the feature graphic and at least 2 screenshots are in.
- [ ] The foreground service declaration has its video.

## The move to the new app id (#456): the order of steps

Installs of the old id `com.github.dm17ryk.smartaikeyboard` move to `com.typegrain.keyboard` through a bridge: the old id's last build, which installs as an update of the old app and offers **Move now**. Do these steps in this order; each one needs the ones before it.

Merging the pull request is safe at any point, even before step 1: nothing signs or publishes a release on its own, and old-id phones keep their dev builds (step 8). But **push no `v*` tag and do not run Bridge release until steps 1 to 5 are done**: without the secrets and variables those runs fail, and with the old repository secrets still in place the keys are not yet split.

**Already set up on GitHub (2026-12-15):**
- Environment **`bridge`**: deployment rule, the branch `master` only. It is for the old key (`ANDROID_*`), and only `bridge-release.yml` names it.
- Environment **`release`**: deployment rule, the tag pattern `v*` only. It is for the new key (`SIGNING_*`), and only `release.yml` names it.
- Tag ruleset **"Version tags: admins only"** (id 29614917, active): only repository admins can create, move or delete `refs/tags/v*`.

An environment's secrets reach only a job that names it and runs on a ref its rule allows. A workflow started by a tag runs the tagged commit's own YAML, so an edited workflow on a `v*` tag could name `release`. It could never name `bridge`, which takes master runs only, and only admins can push `v*` tags. `release.yml` also refuses a tag whose commit is not on master. The old and the new key are never in the same environment.

1. **The old key into `bridge`.** For each of `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`, run `gh secret set <NAME> --env bridge --repo TypeGrain-SW/SmartAIKeyboard`. It asks for the value (paste the one you have), so the value is never on the command line. Or use Settings > Environments > bridge > Add secret.
2. **The new key into `release`.** Run `pwsh -File tools/make_signing_key.ps1` (PowerShell 7) and answer yes twice. It sets the four `SIGNING_*` secrets in the environment `release` and the repository variable `MOVE_TO_CERTS` (the new key's certificate SHA-256, public). Back the key up (the row above).
3. **Delete the repository-level key secrets.** For each `ANDROID_*` and `SIGNING_*` secret that `gh secret list --repo TypeGrain-SW/SmartAIKeyboard` shows, run `gh secret delete <NAME> --repo TypeGrain-SW/SmartAIKeyboard`.
4. **The old key's certificate.** Download the APK of the newest old release from GitHub Releases and run `keytool -printcert -jarfile Typegrain-<version>.apk`. Copy the `SHA256:` line's value, then run `gh variable set MOVE_FROM_CERTS --body <that value> --repo TypeGrain-SW/SmartAIKeyboard`. It is public too: anyone can read it from the APK. It is exactly one certificate; Bridge release refuses more.
5. **Verify.** All of these must hold before any tag or bridge run:
   - `gh api repos/TypeGrain-SW/SmartAIKeyboard/environments/bridge/deployment-branch-policies --jq '.branch_policies[] | [.type, .name]'` prints only `["branch","master"]`.
   - The same for `environments/release` prints only `["tag","v*"]`.
   - `gh api repos/TypeGrain-SW/SmartAIKeyboard/environments/bridge --jq .deployment_branch_policy` (and `.../release`) shows `"custom_branch_policies": true`.
   - `gh secret list --repo TypeGrain-SW/SmartAIKeyboard` shows no `ANDROID_*` and no `SIGNING_*`.
   - `gh secret list --env bridge --repo TypeGrain-SW/SmartAIKeyboard` shows the four `ANDROID_*`, and `--env release` shows the four `SIGNING_*`.
   - `gh variable list --repo TypeGrain-SW/SmartAIKeyboard` shows `MOVE_FROM_CERTS` and `MOVE_TO_CERTS`.
   - `gh api repos/TypeGrain-SW/SmartAIKeyboard/rulesets/29614917 --jq .enforcement` prints `active`.
   - **master is protected.** The environment `bridge` trusts every master run, so the old key is only as safe as master. Anyone who can push to master directly could sign with it.
     - `gh api repos/TypeGrain-SW/SmartAIKeyboard/rules/branches/master --jq '[.[].type]'` must list `"pull_request"` (a ruleset requires a pull request). With classic branch protection instead, `gh api repos/TypeGrain-SW/SmartAIKeyboard/branches/master/protection --jq .required_pull_request_reviews` must not be `null`.
     - That rule's bypass list (`gh api repos/TypeGrain-SW/SmartAIKeyboard/rulesets/<its id> --jq .bypass_actors`) must hold no role, team or app that write users have: admins at most.
   - Optional, stronger: Settings > Environments > bridge > **Required reviewers** (yourself), so every Bridge release run waits for your approval before it can read the old key.
6. **The crash relay.** `cd server/crash-relay` and `npx wrangler deploy`. The new relay serves each app id's own newest dev build (`/v1/dev/latest-<id>`); the old one has only `/v1/dev/latest`, the old id's.
7. **Merge**, if not merged yet. The automatic dev build now builds the new id.
   - It goes to the relay as `dev/latest-com.typegrain.keyboard.json`. Old-id phones still read `dev/latest.json`, which keeps naming the last old-id build, so nothing changes for them yet.
   - It goes to the debug repository **without** becoming its latest release, until step 9. Phones that update through a GitHub token read only the latest release, and an old-id phone's installer refuses a new-id APK.
   - Such a phone (dev channel off) gets no bridge that way either: turn Debug mode on for it before the next step.
   - A dev build published by hand with `tools/publish_dev.sh` before step 9 needs `DEV_NOT_LATEST=1` in its environment.
8. **The dev bridge.** Actions > Dev build > Run workflow on master with **bridge** ticked. It stops unless a new-id build from step 7 is on the relay. The bridge goes to `dev/latest.json`, where old-id dev phones install it, and to the debug repository without becoming its latest. On each phone: **Move now**.
9. **New-id dev builds become latest.** Once the old-id dev phones have moved, run `gh variable set DEV_NEW_ID_LATEST --body true --repo TypeGrain-SW/SmartAIKeyboard`. From the next dev build on, the newest new-id build is the debug repository's latest again, for phones with a token.
10. **The first release of the new id.** Tag a master commit and push the tag: `git tag vX.Y.Z <commit>` and `git push origin vX.Y.Z`. `release.yml` signs it with the new key and pins `MOVE_FROM_CERTS`. It fails while that variable is missing, and when the APK's signer is not `MOVE_TO_CERTS`.
11. **The bridge release.** Actions > Bridge release > Run workflow on master, with a version above every tag so far, step 10's included. A `-beta` suffix does not count: `v1.2.3-beta.1` and `v1.2.3` build the same versionCode. The workflow:
    - checks the version against every tag and release;
    - signs the old id with the old key;
    - checks the APK's package and version (`aapt2`), and that its only signer is `MOVE_FROM_CERTS` (`apksigner`);
    - publishes it without marking it latest.
    The old app's updater finds it by its version and its `.apk.sha256`. On each phone: update, then **Move now**.
    Obtainium's APK filter skips it: its APK is `Typegrain-<version>.apk`, and the filter takes only the new id's `typegrain-<version>.apk` (#457). An Obtainium install without the filter sees it as the newest release until the next new-id release, so publish one soon after, and list the app in Obtainium only after that ([docs/obtainium](../obtainium/README.md)).
12. **Later: close the move.** Once the old installs have moved, run `gh variable set MOVE_WINDOW_CLOSED --body true --repo TypeGrain-SW/SmartAIKeyboard`. Releases may then build without `MOVE_FROM_CERTS`, and take no move.

## App content (Policy > App content)

| Section | Proposed answer | Notes |
|---|---|---|
| **Privacy policy** | Proposed URL: <https://github.com/TypeGrain-SW/SmartAIKeyboard/blob/master/docs/legal/privacy-policy.md> | The app already links to exactly this page (`GithubLinks.PRIVACY_POLICY`), so Play Console and the app show the same one. It meets [Play's rules](https://support.google.com/googleplay/android-developer/answer/10144311) (read 2026-12-22): public, active, not geofenced, not a PDF, not editable by visitors, titled as a privacy policy, naming the app, the developer (TypeGrain) and a contact (typegrainsw@gmail.com). **Not ready yet:** the page still has its draft heading, release conditions and `[Lawyer]` marks. If the file ever moves, change the link in the app and in Play Console together. |
| **App access** | All functionality is available without special access | No login or account. The AI tools need a model download, which any user can do in Settings. |
| **Ads** | No, the app contains no ads | |
| **Content rating** | IARC questionnaire, category *Utility, Productivity, Communication or Other* | No violence, drugs, gambling or horror. No user-to-user interaction or sharing of content between users, and no location sharing. **Profanity and crude humor: yes, as the app is today.** The sound pack **Rude jokes** (#529, `SoundProfile.HUMOR`) plays Russian phrases with swear words. It is marked 18+ and plays only when the user picks it, but it is in the Play build and nothing asks for the user's age. **Little toots**, **Real toots** and similar packs are mild crude humor. Answering "no" would misrepresent the app, which Google can answer with removal or suspension ([content ratings](https://support.google.com/googleplay/android-developer/answer/9898843), read 2026-12-22). `[DECISION: leave Rude jokes out of the Play build (it fits badly with a 13+ target), or declare it and accept a higher rating.]` The answers for both cases are in [Content rating: the answers](#content-rating-the-answers). **Also to think through:** the app gives unrestricted internet access? No (it is not a browser; it opens fixed GitHub pages in the user's browser). The app generates content with AI? Yes: the optional on-device model rewrites text and Draw me makes character pictures; it is the user's own text, nothing is shared with others. |
| **Target audience and content** | Decided (2026-12-22): **13+** | The form has no "13+" box: tick **13-15**, **16-17** and **18 and over**, and none of the younger groups ([target audience](https://support.google.com/googleplay/android-developer/answer/9867159), read 2026-12-22). Not aimed at children; no Families badge. Any age group under 13 would bring the Families policy. Google notes that 13-15 and 16-17 may count as children in some countries `[lawyer]`. The switches that send data by themselves stay locked until the user says they are 16 or older (#451, done). Possible later work, not needed for the test: read Google Play's age signals in the Play build, so that an account Google reports as under 16 cannot turn them on; the app has a hook (`PlayAgeSignal`) but reads nothing today, and the policy does not mention it. Google also rejects a listing that seems to appeal to children under 13: keep cartoon-like skins and sounds out of the graphics. |
| **News app** | No | |
| **COVID-19 apps** | No | |
| **Data safety** | Answers ready: [data-safety-form.md](data-safety-form.md) | #180 is done and the Play bundle has the relay. Required for a closed test. The microphone of My sounds adds no data type. |
| **Government app** | No | |
| **Financial features** | None | |
| **Health** | None | |
| **Advertising ID** | No, checked 2026-12-15 | The **merged** manifest of the Play build has no `com.google.android.gms.permission.AD_ID`: checked in `processPlayManifest`'s output, the manifest-merger report, the APK (`aapt2 dump permissions`) and the bundle's `base/manifest/AndroidManifest.xml` (master `cb685802`). ML Kit `translate` and `language-id` add only `INTERNET` and `ACCESS_NETWORK_STATE`, which the app declares itself. The Play build's permissions, from the APK that CI built on master `770ebd2a` (2026-12-22): `VIBRATE`, `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`, `WAKE_LOCK`, **`RECORD_AUDIO`** (new: My sounds, #577) and androidx.core's own signature permission `<applicationId>.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. No `AD_ID`. CI's **Play build** job (and `release.yml`) fails if `AD_ID` ever reaches the Play APK (`tools/check_play_build.py`); then remove it with `tools:node="remove"` in `app/src/play/AndroidManifest.xml`. |
| **Foreground service permissions** | Declare `dataSync` | `DownloadService` runs as a `dataSync` foreground service (`FOREGROUND_SERVICE_DATA_SYNC`) for the model download the user starts, with a notification. Play asks for a description, the effect on the user if the task is put off or interrupted, a use case from its list (**Network transfer: Upload or download**) and a link to a video that shows the user starting the download ([foreground services](https://support.google.com/googleplay/android-developer/answer/13392821), read 2026-12-22): record the model download started from Settings. `[Owner: record the video on a phone and put it at a link.]` |
| **Microphone (`RECORD_AUDIO`)** | No declaration needed | It is not among the permissions that [Play's policy](https://support.google.com/googleplay/android-developer/answer/9888170) (read 2026-12-22) asks a declaration for; that page asks for permissions to be requested in context. A runtime permission, asked for when the user first taps **Record** on My sounds. The page says before that what it is for. Say so in the test's notes for reviewers: *Settings > Sound & vibration > My sounds; the keyboard itself never records.* |
| **AI-generated content** | **Done** (#676) | The AI panels have **Report** and the one-tap fixes have "Report this result": it opens the feedback form inside the app, so a user can flag offensive output without leaving it. The build must have the relay address (as `release.yml` passes it); without one the action opens GitHub. Why: [Play's AI-Generated Content policy](https://support.google.com/googleplay/android-developer/answer/13985936) (read 2026-12-22) asks apps that generate content with AI to let users report or flag offensive output without leaving the app. Its examples are chatbots and image generators. [Google's guide to it](https://support.google.com/googleplay/android-developer/answer/14094294) leaves out, "at this time", productivity apps that use AI to improve an existing feature, such as suggested e-mail drafts. Rewriting the user's own text is close to that, but keyboards are not named and "Your own" instructions are freer, so the app offers the report in any case. |
| **Restricted permissions** | None in the Play build | `REQUEST_INSTALL_PACKAGES` would need a declaration this app cannot justify; the Play build has neither install permission (#180) nor `REQUEST_DELETE_PACKAGES` (#456), and CI fails if one comes back. The debug and release builds keep all three. |

## Content rating: the answers

Google's help does not list the questions, so these are by topic; the wording in Play Console can differ. The rating is calculated from the answers, and shown before you submit them. The expected ratings are our reading of what [ESRB](https://www.esrb.org/ratings-guide/) and [PEGI](https://www.pegi.info/what-do-the-labels-mean) publish (read 2026-12-22), not a promise.

| Topic | A: without Rude jokes | B: with Rude jokes |
|---|---|---|
| Category | Utility, Productivity, Communication or Other | The same |
| Violence, blood, fear | No | No |
| Sexual content, nudity | No | No. Listen to every phrase of the pack first: some swear words are sexual. |
| **Profanity** | **No.** The app says none. What the user types is the user's own, and the slang writing styles are told to use no rude words unless the text has them (`SlangGuides.kt`). | **Yes, strong.** Spoken Russian swear words. That the pack is optional, marked 18+ and in one language does not make the answer "no". |
| **Crude or toilet humor** | **Yes, mild:** Little toots, Real toots, Piggy grunts | **Yes:** the same, and the phrases |
| Drugs, alcohol, tobacco | No | No. Check the phrases. |
| Gambling, real or simulated | No. Playing cards and Mahjong tiles are only key sounds and looks. | The same |
| Users interact or share content with each other | No | No |
| Shares the user's location | No | No |
| Purchases | No | No |
| Unrestricted internet access | No: fixed pages open in the user's browser | The same |
| AI-generated content, if asked | Yes: the optional on-device model rewrites the user's text and draws pictures of characters | The same |
| **Expected** | ESRB Everyone or Everyone 10+, PEGI 3 or 7 | ESRB Teen at the least ("infrequent use of strong language"), more likely Mature 17+ ("strong language"); PEGI 16. The Russian rating may be the strictest. |
| **Fits the 13+ target?** | Yes | Badly: 13 to 15-year-olds are in the target, and the rating says the app is not for them |

If the pack is taken out of the Play build only, the GitHub builds can keep it: the rating is for the build on Play. If the answers change later, fill in the questionnaire again.

## Keyboard-specific notes (IME)

- **No special form.** Play Console has no declaration for input methods as such, and the app uses no AccessibilityService, so the Accessibility API declaration does not apply. Re-check when submitting.
- **Android's keyboard warning.** When the user enables Typegrain, Android warns that a keyboard "may be able to collect all the text you type, including personal data like passwords and credit card numbers". The listings mention it, and the privacy policy lists what the app keeps and sends. Reviewers read the Data safety form with that warning in mind, so the form, the policy and the listings must agree line by line.
- **The microphone mark on the comma key** stands for a voice input that is not built yet (#53). Decided (2026-12-22): it is hidden until voice input exists, in a code pull request of its own. Upload a build that has that change, so that nobody sees the mark next to the microphone permission and thinks that the keyboard listens.
- **The first run** (Settings > enable the keyboard > choose it) must work for a reviewer without any download. It does: typing works without the AI model.
- **Typed text is not collected in the Play build** (P1), with one opt-in exception: **Also send corrected words** sends common dictionary words of a correction, an undo, a learned word taken back or fixed, or a picked suggestion, after its own consent dialog. The listings name that exception in their privacy section; the form declares it. Anything wider would need a prominent disclosure under the User Data policy (see `docs/legal/data-safety.md` § Prominent disclosure).

## Store listing (Grow users > Store presence)

| Item | Status | Where |
|---|---|---|
| App name | Decided (2026-12-22) | "Typegrain Keyboard" (EN), "Typegrain — клавиатура" (RU), "Typegrain – מקלדת" (HE). |
| Short and full description, EN | Draft, updated 2026-12-22 | [listing-en.md](listing-en.md) |
| Translations, RU and HE | Draft, updated 2026-12-22; needs a native read | [listing-ru.md](listing-ru.md), [listing-he.md](listing-he.md) |
| App icon 512 x 512 | Ready | `docs/brand/logos/google-play-icon-512.png` |
| Feature graphic 1024 x 500 | **Variants made, the owner chooses** `[DECISION]` | Required. See [screenshots.md](screenshots.md#other-graphics-play-asks-for). |
| Phone screenshots (2-8) | Plan and script ready; to be made again | After the microphone mark on the comma key is hidden: [screenshots.md](screenshots.md), `tools/make_play_screenshots.py` |
| 7" and 10" tablet screenshots | Decided (2026-12-22): none in the closed test | Optional for Play. The plan stays in [screenshots.md](screenshots.md) for later. |
| App category | Decided (2026-12-22): **Tools** | Play has no keyboard category; keyboards are listed under Tools or Personalization. Tools fits a typing tool with AI fixes; Personalization fits a themes-first pitch. |
| Tags | Pick in Console | Up to 5, from Play's list. Choose by what the app does (keyboard, typing, translation), not by other apps. |
| Contact email | Decided (2026-12-22): typegrainsw@gmail.com | Required and shown publicly on the listing. It is also the developer e-mail and the privacy policy's contact. |
| Website | Optional | The repository's README or a Pages site. |
| Contact phone | Optional | Leave empty. |
| Developer name | Decided (2026-12-22): **TypeGrain** | Shown on the listing; the privacy policy and the terms name the same. The app itself is written **Typegrain**. |
| **What else Google shows about the developer** | Known to the owner (2026-12-22) | On a personal account Google shows the developer's legal name, country and developer e-mail on Google Play, whatever the developer name is. **Once the app earns money on Google Play, the full address becomes public too.** Both from [required account information](https://support.google.com/googleplay/android-developer/answer/13628312), read 2026-12-22; the page on [contact information](https://support.google.com/googleplay/android-developer/answer/10840893) names only the developer e-mail as shown. Think of it before adding purchases or subscriptions. |

## After publishing

- The GitHub Releases APK and the Play app share the application id and the signing key (#454), so either one updates the other. Both updaters must not fight: a Play install never updates itself (#180), a GitHub install updates from the Releases (#335).
- **Feedback messages: someone has to delete them after one year.** The privacy policy promises it (decided 2026-12-22), and nothing does it today: the relay deletes only its own records after 90 days, and no workflow deletes an issue in the private repository. Either an admin of that repository deletes the issues older than a year by hand, on a fixed day each month, or it gets automated. The first ones are due in December 2027.
- Answer the Data safety form again whenever a change adds a network call or a data type. The inventory's "changes to watch" list is the trigger.
