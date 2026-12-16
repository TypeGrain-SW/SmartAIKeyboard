title: After the move, the new Typegrain asks for the log consents by itself
issue: 474
---
Right after Move now, when the new Typegrain's Settings first shows, it asks for Debug mode's OK to send the full log and for the OK to send corrected words, one after another, only for those that were on in the old app.
It asks once, one question at a time, and again only a question left open when the phone turned or the app closed; Not now keeps the logs on the phone unsent, and the Debug and Typing logs pages still ask later. The request to remove the old app comes after the last answer.

Test:
- On a phone with Debug mode and the corrected words on in the old Typegrain, tap Move now and finish the move.
- When the new Typegrain's Settings shows, it asks for the full-log OK, then for the words OK; answer both and check nothing waits unsent.
- Leave the app and come back: it does not ask again by itself. After the last answer it offers to remove the old app.
- Move again on a second phone and turn the phone while the full-log question shows: it is asked again, and the words follow.

Watch for:
- No question after the move, or a question for a log that was off.
- Two questions on top of each other, or the words asked before the full log.
- The remove-old-app screen covering a question.
