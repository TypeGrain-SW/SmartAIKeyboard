title: Hebrew: a typo in a word with an attached prefix is put right
issue: 504
events: word, undo
---
A Hebrew word with a prefix in front (ב, ה, ו, כ, ל, מ, ש or a chain of them) that the dictionary has only without it, like `במרגרינה`, was accepted when typed right, but a typo in it got no suggestion. Now the word behind the prefix is searched as well, and the prefix put back.

Test:
- In Hebrew, type `השתמשה במרגרינב` and press Space. Check that it becomes `השתמשה במרגרינה`.
- Type `ופתרונ` and press Space. Check that it becomes `ופתרון`, not `פתרון`.
- Type `במרגרינה` and press Space. Check that it stays as typed.

Watch for:
- A rare Hebrew word typed right that is now changed into a prefix and another word.
- Hebrew suggestions that appear later than before while typing.
