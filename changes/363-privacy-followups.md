title: Updates refuse plain-http redirects; the release updater's state stays out of backups
issue: 363
---
The update checks and downloads now follow a GitHub redirect only to an https address. A redirect to plain http stops the check or download with an error. Android backup and phone-to-phone transfer leave out the release updater's state (its last check, the version found and Beta versions), as they leave out the other state of this phone. The note above the translation packs in Settings > On-device AI now says every time ML Kit starts. The privacy policy lists every permission of the Google Play build.

Test:
- On a release build, open Settings > About and tap Check for updates: it still says Up to date, or shows the new version.
- With a newer release published, tap Download and install: it still downloads, checks and installs.
- On a dev build with Debug mode on, tap Check for update on the Debug page: dev builds still install.
- Open Settings > On-device AI: the note above the translation packs says that ML Kit first starts from Translate or a Download tap, and after that also when this page opens.

Watch for:
- An update check or download that fails with "without a new https address" although GitHub is reachable.
