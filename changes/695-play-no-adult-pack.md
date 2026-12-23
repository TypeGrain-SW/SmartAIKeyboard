title: The 18+ sound pack "Rude jokes" is left out of the Google Play version
issue: 695
---
The Google Play version of the keyboard no longer has the sound pack "Rude jokes": its recordings are not in the app and it is not in the sound list. The GitHub and dev versions keep it, marked 18+. If your settings name the pack (a restored backup, or a move from the GitHub version), the Play version plays the sound of "Follow the skin" instead and the choice is kept for a version that has the pack.

Test:
- Google Play version: open Settings > Sound & vibration > Sound. There is no "Rude jokes", and "Follow the skin" is the one chosen if the pack was chosen before.
- GitHub or dev version: "Rude jokes (18+)" is still under Voices, and it plays when picked.

Watch for:
- An empty or unnamed entry in the sound list, or a crash when the stored pack is missing.