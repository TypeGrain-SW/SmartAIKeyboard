title: Also send corrected words names every case it sends, and asks again once
issue: 437
---
The note and the consent text of Also send corrected words said words go only when the keyboard corrected one or you undid a correction. The logs also hold the words of a suggestion you picked and of a word you later changed back or fixed yourself. Now the note names all four cases, and the consent text lists them one by one with the words each sends. A correction also sends up to three words the keyboard considered, usually including the one it chose, and a merge sends every word you typed. If any word of that case, apart from those the keyboard only considered, has a capital letter, every word of that case goes as its length only. In English, Russian and Hebrew. What is sent did not change.

If Also send corrected words was already on, the app asks again once, the next time you open Help & feedback, with the new text. Until you agree, the logs hold word lengths only and the words logs not sent yet stay on the phone. Keep it on sends them again; Turn it off, or closing the question, turns the switch off and deletes those logs.

Test:
- In Help & feedback, under Typing logs, read the note under Also send corrected words: it names the four cases and the capital-letter rule.
- Turn on Anonymous typing stats: the Also send corrected words question lists the four cases, then says only common dictionary words are sent and nothing else you type.
- With Also send corrected words on from an older version, update and open Help & feedback: Keep sending corrected words? shows once. Tap Keep it on: the switch stays on and the question does not come back.
- Repeat from the older build (switch on there, then update) and tap Turn it off: the switch turns off.
- Do the same with the phone in Russian and in Hebrew.

Watch for:
- Text cut short or running off the dialog, in any of the three languages.
- A case in the text that differs between the languages.
- The question coming back after you answered it, or showing when the switch was off.
