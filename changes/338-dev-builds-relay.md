title: Dev builds install through the crash relay, with no GitHub token
issue: 338
events: settings_debug
---
With Debug mode on, a dev build finds each new dev build on the crash relay, checks its SHA-256 and installs it, with no GitHub token. The token is asked only when the relay has no dev build.
The Debug page says that dev builds are signed with the dev key, so a dev build and a release build cannot update each other.

Test:
- On a dev build, delete the GitHub token, turn Debug mode on, and tap Check for update on the Debug page: it says Up to date or Installing build.
- After the next merge to master, close the keyboard: the new dev build installs by itself, and settings, dictionaries and models are still there.
- Turn Debug mode off with no token and tap Check for update: it says to turn on Debug mode.
- Read the Dev builds section of the Debug page.

Watch for:
- A dev build installed with Debug mode off and no token saved.
- An install that goes ahead when the download fails or does not match its SHA-256.
- A status line that says the check failed while the relay and the network are up.
