# Typegrain in Obtainium (#457)

[Obtainium](https://github.com/ImranR98/Obtainium) installs and updates Android apps straight from their GitHub releases. This folder holds Typegrain's entry for Obtainium's crowd-sourced app list, [apps.obtainium.imranr.dev](https://apps.obtainium.imranr.dev). The entry is **not submitted yet**: submitting it is a decision for the maintainer.

## What Obtainium sees

- Each `v*` release (`release.yml`) has one phone APK, `typegrain-<version>.apk`, in lower case, and its `typegrain-<version>.apk.sha256sum`. Obtainium takes only `.apk` (and APK container) files, so the checksum is never offered.
- The APK filter `^typegrain-[0-9][0-9A-Za-z.-]*\.apk$` takes exactly that APK. Obtainium's filter is case-sensitive, so it never takes `Typegrain-<version>.apk`: the old app id's releases and the bridge (`bridge-release.yml`, #456) keep that name. `release.yml` publishes each release as a draft first and works on it by its release id: it deletes leftover drafts of the same tag (never a published release), counts the files GitHub lists for the new draft, and makes it public only when the filter takes exactly the one APK; a failed run deletes its draft. `bridge-release.yml` fails when the filter would take the bridge.
- `native-llm-N` releases (`native-llm.yml`) are pre-releases with no APK at all. Dev builds (`dev-build.yml`, `tools/dev_release.sh`, `tools/publish_dev.sh`) go to the separate, private debug repository, never to this one.
- The tag `vX.Y.Z` is the version: `release.yml` builds `versionName` X.Y.Z from it and checks it in the APK. A tag with a suffix (`v1.2.3-beta.1`) is published as a GitHub pre-release, which Obtainium skips unless **Include prereleases** is on.
- Every release is signed with our own key (#454), the same key as the Play build, so an Obtainium install, an APK install and a Play install update one another.
- A Typegrain that Obtainium installed leaves updates to Obtainium: its own release updater (#335) makes no daily check, shows no notification and has no Download and install. About says "Obtainium installed Typegrain, so updates come through Obtainium." Obtainium's package ids are `dev.imranr.obtainium`, `dev.imranr.obtainium.fdroid` and `dev.imranr.obtainium.debug` (Obtainium's own `isObtainiumVariant`); the release build lists them in its manifest's `<queries>`, as Android 11 and later hide the installer's name otherwise.
- The limit: Typegrain knows Obtainium only as the app Android recorded as its installer. A Typegrain installed from an APK file and then tracked by Obtainium keeps its own updater until Obtainium installs an update with its standard installer. One that Obtainium installs through Shizuku or root, which record another installer (Play, or the shell), keeps its own updater for good.

**Without the filter** (a user who adds the repository by hand with default settings), Obtainium takes the newest release by date that has an APK. The bridge is the old app id, so Obtainium would offer it and then refuse it (package id mismatch) until the next release of the new id. Publish a new-id release soon after the bridge, and submit this entry only after that.

**The draft flow has not run yet** (the signing secrets were not set up when it was written). Make the first release after the setup a throwaway pre-release: push the tag `v0.0.1-rc.1` (not `v0.0.0-rc.1`, whose versionCode would be 0, which Android documents as invalid) and check that the run publishes one pre-release with `typegrain-0.0.1-rc.1.apk` and its `.sha256sum`, that no draft is left on the Releases page, and that the pre-release did not become Latest. Then delete that release and its tag at once. The in-app updater never offers it (its version is lower than any real one), but Obtainium with **Include prereleases** on offers any newer-dated release whose version differs, so do this before Typegrain is in Obtainium's list.

## The entry

[`com.typegrain.keyboard.json`](com.typegrain.keyboard.json) is in the list's format for `public/data/apps/complex/` (an app with `additionalSettings`). It sets only what differs from the defaults, as the list asks:

- `apkFilterRegEx`: `^typegrain-[0-9][0-9A-Za-z.-]*\.apk$`
- `includePrereleases`: `false` (betas stay opt-in; a user can turn it on in Obtainium)
- `fallbackToOlderReleases`: `true` (Obtainium's default: a release without a matching APK, such as the bridge, is skipped)

The description says Typegrain is meant for all languages, in English, Russian and Hebrew.

## How to submit it

1. Check the list's rules in [CONTRIBUTING.md](https://github.com/ImranR98/apps.obtainium.imranr.dev/blob/main/CONTRIBUTING.md) and [APP_CRITERIA.md](https://github.com/ImranR98/apps.obtainium.imranr.dev/blob/main/APP_CRITERIA.md). They ask for **at least 35 stars** on the repository and a project **at least 4 months old**, and they look harder at sources not updated in the last 12 months. On 2026-12-16 the repository had 1 star, so the entry would be refused today.
2. Make sure a release of the new id (`com.typegrain.keyboard`) is out and is newer than the bridge.
3. Fork `ImranR98/apps.obtainium.imranr.dev` and copy `com.typegrain.keyboard.json` to `public/data/apps/complex/com.typegrain.keyboard.json`.
4. Optional: run `npm i` once, then `npm run validate:check` (checks the icon link) and `npm run dev` to see the entry.
5. Open a pull request that adds the one file. Say that the repository is the official source and that the APK filter keeps out the old app id's releases.

## Adding it without the list

- `obtainium://add/https://github.com/TypeGrain-SW/SmartAIKeyboard` opens Obtainium's Add app page for the repository with default settings. GitHub shows `obtainium://` addresses as text, not as links, so the READMEs and the release notes give it to copy.
- An `obtainium://app/<URL-encoded JSON>` link carries the settings too (the entry's `id`, `url`, `author`, `name` and `additionalSettings`). The list's own redirect page (`https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/...`) works as a clickable link on GitHub, but it loads that site's analytics and ad script, so the READMEs do not use it.
