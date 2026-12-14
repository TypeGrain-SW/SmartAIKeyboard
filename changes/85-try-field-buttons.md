title: Debug mode: Done and Send logs under the Try typing here field
issue: 85
events: log_upload
---
With Debug mode on, the Try typing here field on the Settings home page has two buttons under it. Done takes the text as a sent message: the keyboard logs its final text and learns from it, as after an app's Send button, and the field empties. Send logs sends the logs at once, as Send logs now on the Debug page does, and says what it did under the buttons.
Without Debug mode the home page looks as before.

Test:
- Turn on Debug mode, go back to the home page: Done and Send logs are under the field. Turn it off: they are gone.
- Type a message in the field and tap Done: the field empties and the keyboard stays open. Then tap Send logs: "Sending…", then the result, show under the buttons.
- In the sent log, the message's whole text is there as a `text` event sent from the field.
- Turn on incognito, type and tap Done: the field empties, and the log has no text of it.

Watch for:
- Done leaving the text in the field, or the keyboard closing.
- A sent `text` event with no text, or with only part of the message.
