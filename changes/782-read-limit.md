title: The keyboard no longer freezes when an app is slow to answer
issue: 782
events: read_cut
---
Each key asks the app for the text around the cursor. When the app is busy, Android waits up to 2 seconds for each answer, and one key could ask a dozen times, long enough for Android to report the keyboard as not responding.
Now one key waits for the app at most 0.4 seconds in all, plus the one answer under way. After such a key, the next keys type exactly what you press, without correction, for a second, or until the app reports where its cursor is; if the app is slow again, for 2, then 4 seconds. The word you were typing is then checked against the field, or left as typed. Undo and Redo do nothing when the app does not answer in time, and the writing tools do not start on text they could not read.
On a phone that answers in time (most of the time on every phone seen so far) nothing changes.

Test:
- Type a few sentences in Telegram, WhatsApp and a browser's address bar: corrections, suggestions and Shift work as before.
- With debug mode on, look in the log for read_cut: it should not appear in normal typing.

Watch for:
- A word left uncorrected for no reason, or a letter typed in a wrong place, right after the phone was busy (an app starting, a large paste).
