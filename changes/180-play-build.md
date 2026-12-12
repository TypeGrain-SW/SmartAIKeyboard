title: A Google Play build without Debug mode, the dev updates or the release updater
issue: 180
---
The Google Play build leaves out Debug mode, the development updates and the GitHub release updater, with the two install permissions. The "Help make Typegrain better" typing logs stay. Dev and GitHub builds are unchanged.

Test:
- On the Play build, open Settings: the home list has no Debug row, and About has no Check for updates.
- On the Play build, open Help & feedback: the crash card still has Anonymous typing stats and Also send corrected words.
- On a dev build, Settings still has Debug, and Debug mode and its dev updates work as before.

Watch for:
- A Play build that asks to install apps, or shows an update card or a Debug page.
