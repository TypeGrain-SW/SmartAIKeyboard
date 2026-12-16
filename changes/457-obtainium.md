title: Obtainium installs and updates Typegrain from GitHub releases
issue: 457
events: settings_about
---
Each release has one phone APK, typegrain-<version>.apk, that Obtainium's APK filter takes; the bridge and old releases never match it.
When Obtainium installed Typegrain, the app's own updater stays quiet: About says updates come through Obtainium.
The READMEs show how to add Typegrain to Obtainium.

Test:
- Install Typegrain with Obtainium from https://github.com/TypeGrain-SW/SmartAIKeyboard, then open Settings > About.
- Check that About says Installed from Obtainium and Updates says they come through Obtainium, with no Check for updates button.
- Install the APK from Releases by hand instead: About shows Check for updates as before.
- On that hand-installed phone, let Obtainium install the next update: Typegrain's own "new version" notification, if any, goes the next time the keyboard closes.

Watch for:
- Obtainium offering a file other than typegrain-<version>.apk, or the old app's release.
- A notification from Typegrain about a new version on a phone where Obtainium installed it.
