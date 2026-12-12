title: Typing logs through the crash relay, with two opt-in levels below Debug mode
issue: 336
events: log_upload, settings_help, settings_debug
---
Debug logs go through the crash relay once a day on Wi-Fi under the random install id; the GitHub token now only installs dev builds. Debug mode sends the full log, and its dialog says so.
Help & feedback has two new switches, off by default: Anonymous typing stats (no words or text, only key timings, touch positions and correction counts) and Also send corrected words (common dictionary words only).
Every log consent, the Debug page and the privacy policy say the logs are checked by a script, not read by the developer, and deleted after 30 days.

Test:
- Open Settings > Help & feedback, turn on Anonymous typing stats, read the dialog, then the suggestion to also send corrected words.
- Check that the install id shows under the switches, and that turning the stats off turns the corrected words off too.
- Turn on Debug mode and read its dialog: it says the full log, with the words you type, is sent through the crash relay.
- On the Debug page, tap Send logs now and read the status line.
- With Debug mode and Anonymous typing stats both on, turn the stats off: Send logs now still sends Debug mode's full log.
- With the stats on and no network, type a while, tap Send logs now (it says what failed), then again on Wi-Fi: the logs go.
- Save a token and tap Check for update: it says Up to date or Installing build; the token page link asks for Contents: Read-only.

Watch for:
- A log sent on mobile data without Send logs now, or more than once a day.
- Any letter, word or field text in a log sent with Anonymous typing stats only.
- A word that is not a common dictionary word, a name or a number in a log with corrected words.
- Logs still sent after their switch, or Debug mode, was turned off.
- Logs lost after a failed send, or Debug mode's log deleted when only the stats were turned off.
