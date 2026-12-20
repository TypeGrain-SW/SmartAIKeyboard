title: A very rare dictionary word no longer blocks the fix to a common word one key away
issue: 512
events: word, undo, learn_fix
---
A word the dictionary has but that is very rare (under three times in ten million words), typed one neighbouring key away from a far more common word, is now put right when the word before asks for the common word: `Сейчас кхал` becomes `Сейчас ехал`.
After you have changed such a rare word (under 2 in a million) to that common word by hand, the keyboard makes the fix itself instead of keeping the rare word: `я ге` becomes `я не`.
A rare word you have typed before or kept as typed stays, and so does one with a capital in the middle of a sentence (a name).

Test:
- In Russian, type `Сейчас кхал` and press Space. Check that it becomes `Сейчас ехал`.
- Type `и ана` and press Space: the rare word `ана` stays (it is not that rare).
- Type `Сейчас кхал `, press Delete right away to undo, then type `сейчас кхал ` again: it stays.
- Type `да, ге` and press Space: `ге` stays (no word before it to go by). Change it to `не` by hand and send the message. In a new message type `я ге` and press Space: check for `я не`.

Watch for:
- A real but rare word you typed on purpose that is turned into a more common word one key away.
