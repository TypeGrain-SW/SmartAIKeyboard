title: Delete in a busy app deletes only the selection, also with no word being typed
issue: 838
events: pick_up
---
When an app is busy, it can tell the keyboard about a new selection only after the next key. If no word was being typed and you selected text that started right after a word's letters, Delete in such an app still took the letter before the selection too: "one t[wo] three" became "one  three". The keyboard went by the old cursor and took the word before it back up to edit it. Now the keyboard checks the selection in the same read it makes to take a word back up, and Delete deletes only the selection. It reads the text no more often than before.

Test:
- In a busy app or a slow web page, type "one two three four ", select "wo" in "two", and press Delete at once: "one t three four" is left.
- Select " two" right after "one" and press Delete at once: "one three four" is left.
- Select the end of the last word and press Delete at once: only the selected letters go.
- Hold Delete at the end of a word with nothing selected: it deletes letter by letter as before, as fast as before.

Watch for:
- A letter before the selection deleted with it.
- Delete at the end of a word, with nothing selected, no longer taking the word back up to edit it.
