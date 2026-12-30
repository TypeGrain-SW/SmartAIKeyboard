title: A lost last letter is no longer read as a far wrong key
issue: 895
---
In a word of six letters or more, the keyboard now prefers the word that only lost its last letter,
unless the word with another last letter is much likelier: "что приехат" becomes "что приехать", not "что приехал".

Test:
- In Russian type "что приехат " and "большу ": the text is "что приехать " and "большую ".
- Type "отлични ": it becomes "отлично", as before.

Watch for:
- A word whose last letter you hit wrong, far from its key, that now gets one letter more instead.
