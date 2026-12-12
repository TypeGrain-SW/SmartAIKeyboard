title: One edit, undo or pick no longer adds a word to your dictionary: it must come up twice
issue: 89
events: undo_kept, learn_fix, learn_revert
---
A new word joins your learned words only once it came up in two messages: undone, picked as typed or edited into in one, kept in an earlier one too. Kept as typed, it still needs three times.
Strings that are not words are never learned on their own: a letter three times in a row, letters of two alphabets, digits or punctuation, a piece of a longer word. A dictionary word you put back over a correction is still kept as typed at once; words you add by hand and words learned before stay.

Test:
- Type a made-up word such as `blorptix`, let it be corrected, undo it and send the message: it is not in Learned words.
- In the next message type `blorptix` again and undo the correction (or pick it as typed): now it is in Learned words.
- Type a made-up Russian or Hebrew word, fix one letter of it by hand and send: it is not learned. Use it again in another message and fix it again: it is learned.
- Type key mashing with a run of letters (`qzxxxw`, `фывааапр`) in several messages: it is never learned.

Watch for:
- A word you undid being corrected again later in the same message.
- A real new word that is never learned however often you use it.
