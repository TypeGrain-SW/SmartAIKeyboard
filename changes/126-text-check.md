title: Spelling and punctuation check: a chip suggests fixes, nothing changes by itself
issue: 126
events: text_check_list, text_check_apply
---
After a sentence, a few words or a pause, a chip on the bar says how many fixes it suggests: spaces around punctuation, a word typed twice, a capital at the start of a sentence, "i" in English, commas before что/чтобы/который in Russian, final letters in Hebrew.
Tap the chip for the list (before → after, with why); tap a row to apply it, or Apply all; Ignore hides them for that text. Settings > Autocorrect: Spelling and punctuation check, Off or Suggest.

Test:
- Type "Hello , world. how are you? " and wait a second: the chip says "2 suggestions" and the text stays as typed.
- Tap the chip, then Apply all: the text becomes "Hello, world. How are you? ". Tap Undo: it comes back.
- Type the same text again, open the list and tap Ignore: the chip goes and does not come back for that text.
- In Russian, type "Я думаю что он прав. " and in Hebrew "שלומ לכמ. ": each gets a chip with its fix.
- Set Spelling and punctuation check to Off: no chip appears.

Watch for:
- Typing that feels slower, or a chip that shows while a word is being typed.
- A suggestion that is wrong for correct text.
- The chip staying after the field changes or the keyboard hides.
