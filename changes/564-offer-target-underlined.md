title: The word a strip offer would replace is underlined in the message
issue: 564
events: nlm_recheck, cursor_word
---
While the strip offers to change a word other than the one being typed (the "↺" re-check at the end of a sentence, or the suggestions for a word you put the cursor in), that word is underlined in the message.
The underline goes with the offer: on the next key, a cursor move, a pick, or when the keyboard hides. The strip itself is unchanged.

Test:
- Type "I will see yon tomorrow. " and wait for "↺ you" on the left of the strip: "yon" is underlined in the message.
- Type the next letter: the underline goes, the letter goes in after the sentence, and "yon" stays as it was.
- Get the offer again, then press Delete, move the cursor, or hide the keyboard: the underline goes each time and the text is as it was.
- Get the offer again and tap "↺ you": "yon" becomes "you", with no underline left.
- Type "the quick bronw fox", tap into "bronw": it is underlined while "brown" is on the strip; tap "brown" or tap elsewhere and the underline goes.
- Do the same in Russian and in Hebrew.

Watch for:
- A letter typed right after an offer replacing the underlined word or joining it.
- An underline left behind after the offer is gone.
- An app that shows no underline behaving any other way than before.
