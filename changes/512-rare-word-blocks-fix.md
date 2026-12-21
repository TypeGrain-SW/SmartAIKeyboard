title: A very rare dictionary word no longer blocks the fix to a common word one key away
issue: 512
events: word, undo, learn_fix
---
A word the dictionary has but that is very rare (under 2.5 in ten million words), typed one neighbouring key away from a far more common word, is now put right after a word or at the start of a sentence: `Сейчас кхал` becomes `Сейчас ехал`.
After you have changed a rare word (under 2 in a million) to that common word by hand, the keyboard makes the fix itself instead of keeping the rare word: `я ге` becomes `я не`.
A rare word you have typed before or kept as typed stays, as do names and every such word with personal suggestions off. A two-letter word is changed only after you have fixed it by hand before.

Test:
- In Russian, type `Сейчас кхал` and press Space. Check that it becomes `Сейчас ехал`. In a new message, type `Кхал` and press Space: check for `Ехал`.
- Type `и ана` and press Space: the rare word `ана` stays (it is not that rare). Type `я пожарил` and press Space: it stays.
- Type `Сейчас кхал `, press Delete right away to undo, then type `сейчас кхал ` again: it stays.
- Type `я ге` and press Space. If `ге` stays, change it to `не` by hand and send the message. In a new message type `я ге` and press Space again: check for `я не` (before, `ге` stayed even after the hand fix).

Watch for:
- A real but rare word you typed on purpose that is turned into a more common word one key away, at the start of a message too.
