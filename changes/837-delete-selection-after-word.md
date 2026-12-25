title: Delete with text selected right after a word deletes only the selection
issue: 837
events: pick_up
---
When no word was being typed and you selected text that started right after a word's letters, such as "wo" in "two" or " two" after "one", Delete deleted the selection and the letter before it too: "one t[wo]" became "one " and "one[ two]" became "on". Shift + Delete did the same. The keyboard took the word before the selection back up to edit it, as it does for Delete at the end of a word, and dropped its last letter. Now Delete with text selected deletes the selection only, and the letters before it stay as they are and are not taken for a word you typed. The keyboard reads the text no more often than before.

Test:
- Type "one two three four ", select "wo" in "two", and press Delete: "one t three four" is left.
- Select " two" right after "one" and press Delete: "one three four" is left. Do the same with Shift + Delete.
- Select "wo" again, then tap Copy (on the edit panel or in the Undo menu), Case in the Undo menu, or open the emoji panel and go back, and press Delete: only the selection goes.
- Select the end of the last word and press Delete, then Space: the letters left stay as they are.
- Press Undo after such a Delete: the selected text comes back.
- Hold Delete at the end of a word with nothing selected: it deletes letter by letter as before, as fast as before.

Watch for:
- A letter before the selection deleted with it.
- The letters left after a Delete of a selection corrected or underlined as a word being typed.
