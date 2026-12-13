title: Debug page: the Send logs result shows right under its button
issue: 368
events: log_upload
---
Send logs now says what it did on a line right under the button (sending, how many logs it sent, nothing to send, or what failed), not at the end of the page under Check for update. Share logs, New install id and the Debug mode switch say what they did on that line too; the token buttons and Check for update keep theirs at the end of the page.
The counts read right in English, Russian and Hebrew ("Sent 1 log", "Sent 3 logs"), and the line keeps the last send's result, with its time, the next time the page opens.

Test:
- Open Settings > Debug with Debug mode on and tap Send logs now: "Sending…", then the result, show right under the button.
- Check the count: "Sent 1 log" for one log, "Sent 3 logs" for three; with the phone in Russian or Hebrew, the count's words agree with the number.
- Tap Send logs now again with nothing new: it says there is nothing to send. Turn on airplane mode and tap it: it says what failed.
- Leave the page and open it again: the last result, with its time, is still under the button.
- Tap Check for update: its result shows at the end of the page, and the send's line stays as it was.

Watch for:
- A send's result at the end of the page, or an update check's result under Send logs now.
- An empty gap under Send logs now before anything was sent.
- A count whose word does not agree with its number in any language.
