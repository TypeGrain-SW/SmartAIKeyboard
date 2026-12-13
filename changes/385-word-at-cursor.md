title: Tap into any word of the message to see its suggestions
issue: 385
events: cursor_word, cursor_pick
---
Put the cursor at the start, in the middle or at the end of a word already in the field: the strip shows suggestions for that word.
Tapping one replaces the whole word, keeps its capital, puts the cursor after it, and one Undo takes it back.

Test:
- Type "the quick bronw fox", then tap into the middle of "bronw": "brown" is on the strip; tap it and the whole word becomes "brown", the cursor after it.
- Tap at the very start and at the very end of a misspelt word: the same suggestions show.
- Tap Undo right after picking: the old word comes back in one step.
- Tap into "Bronw" at the start of a sentence: the suggestion is "Brown", with its capital.
- Tap into a word with an apostrophe ("cna't") or a hyphen ("кто-то"): the whole word is replaced, the ending after the apostrophe kept.
- Switch to Hebrew, type a word with a typo and tap into it: its suggestions show and replace it.
- Tap into a word in a password field or with incognito on: nothing shows in the password field; with incognito the pick works but nothing is learned.

Watch for:
- Suggestions popping up while you type, or a slow tap in a long message.
- A link, an e-mail address or a word glued to digits getting suggestions.
- The strip staying after you type a key or move the cursor away.
