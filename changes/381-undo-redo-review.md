title: Undo and Redo: sent messages stay gone, selections and quick typing undo right
issue: 381
events: undo_tap, redo_tap
---
A message sent with the app's own Send button, or by Enter in an app that sends on it, never comes back with Undo, even when the next letter comes right after; select all, then Undo, no longer counts as an empty field.
Typing over a selection or where the cursor was moved is a step of its own, and a word, paste or emoji stays its own step even when the next key comes fast; Undo replaces only its own text, also in editors that keep the word underlined.
Undo of a correction is greyed out in fields where it could not work, and takes back only the corrected word, not the same word elsewhere; when the keyboard cannot tell what a key or a paste did, Undo loses its steps rather than bring back sent text, it never takes away text the app put in itself (its own emoji included), and it writes nothing in an app that keeps its own underlined text.

Test:
- In a chat app, type a message and send it with the app's Send button, then tap Undo: the sent text does not come back. Do it again with a Backspace right before Send.
- Type two words, select all the text, then tap Undo: only the last word goes, and the rest stays.
- Type a word, select a few letters in the middle of it, type a letter over them, then tap Undo: the letters come back selected; a second Undo takes the word away.
- Type a word, a space and the next word quickly: Undo takes back one word at a time.
- Paste with the clipboard chip and type a letter right after: the first Undo takes back only the letter.
- Put the cursor at the start of a message and type a letter: Undo takes back only that letter. Do the same at the start of the word just typed.
- In an app that sends on Enter, type a message and press Enter, then tap Undo: the sent text does not come back.
- Select all the text and press Delete (or Cut in the editing panel), then tap Undo: the text comes back. Delete a word letter by letter, or with the word Delete, then Undo: it comes back too. Holding Delete across spaces down to an empty field may leave nothing to undo: that is expected.
- Select all the text, tap the app's Send and type a letter right away: Undo never brings the sent text back.
- Type "far a fsr " (corrected to "far a far "), tap right after the first "far" and tap Undo at once: the first "far" stays.
- With corrections off, press Delete and type a letter right after it: the letter goes in; Undo may have nothing older to take back. That is expected.
- Type a message, send it with the app's Send button and paste at once with Paste in the editing panel, then tap Undo: the sent text does not come back. A paste from the editing panel in a normal message is one Undo step.
- In a message with a link or bold word, put the cursor right before its first letter and type that same letter: Undo takes back the typed letter, and the link or bold stays, also after a tap at the end of the message first, even a quick one right after the letter.
- Copy a link with a label from a web page and paste it in a note app that keeps links: Undo may be greyed out right after it, and Undo or Redo never leaves the label without its link.
- In a chat app whose Delete is its own (a number field, some messengers), press Delete, then send with the app's Send button while it puts a draft or reply text in: Undo does not bring the sent text back.
- Put an emoji in with the app's own emoji button (not the keyboard's) and type a word: Undo takes back the word, never the app's emoji, and goes back no further.
- Select a few words and type a digit over them: no slow key.
- In "x1", tap between "x" and "1" and type "1" at once, as fast as you can: Undo takes back the typed "1" or is greyed out, and never the "1" that was there. Do it again with a tap at the start of the message right after the "1". Do the same after selecting a word with a long press, and after dragging the cursor handle.
- In "111" with the first "1" bold, put the cursor after it and type "1", tap at the start, wait a moment, tap after the second "1" and type "1": Undo takes back that "1", and the bold one stays. Do it again with Undo right after the last "1".
- In "aa" with the second "a" bold, select that "a" and slide left from Delete (or press the word Delete): the first "a" goes; Undo puts it back before the bold one, which stays bold and selected.
- Type a message, send it with the app's Send button while it puts a reply text in, and press the word Delete at once: Undo never brings the sent text back.
- In "x111y" with the first "1" bold, type "2" after "x", then tap before "y" and type "1" at once, as fast as you can: Undo takes back one digit at a time or is greyed out, and the bold "1" always stays.
- Type "a fsr " (corrected to "a far "), let an app with its own formatting rewrite the word in place, then tap Undo: the corrected word is not turned back into "fsr", also after the app puts "far" back.
- With English and Russian on, type "a tеh " with a Russian "е" (corrected to "a the "), then tap Undo: "tеh" comes back as typed, with the Russian "е", never as a Latin "teh".
- Type a word, tap Undo, then let the app put text in and clear the field (a draft it sends at once): Redo puts nothing back.
- In an app that puts its own emoji or text in at the cursor and keeps it underlined, type a word and tap Undo: Undo writes nothing, or takes back only the typed word; it never moves a letter or takes the app's text.
- With nothing selected, tap Cut in the editing panel right as the app shortens the draft: Undo never puts back what the app took away. Cut with nothing selected changes nothing.
- Type a word, tap Undo, press an arrow key, then let the app put a draft in and send it at once: Redo puts nothing back.
- In an app that underlines its own text, once it ends that and moves the cursor at the same time, type a word: Undo takes it back. Do it again with an arrow key that ends the underline.
- In "a fsr" with "fsr" bold, put the cursor after "a " and type "fsr " (corrected to "a far fsr"), then tap Undo twice: the first gives "a fsrfsr", the second takes the typed "fsr" away, and the bold "fsr" stays.
- Type a word, tap Undo, then let the app put a draft back underlined with the cursor at its start and send it: Redo puts nothing back.
- In a chat app that puts a draft in place of the sent message, send a message and press Backspace in the editing panel at once: Undo puts back only what Backspace took from the draft, never the sent text. Do it again with Delete on the keys, pressed twice with the Send in between.
- Type "fsr " right as the keyboard opens (before the dictionary is ready): once it corrects the word to "far ", Undo gives "fsr" back. With English and Russian on, do it with "tеh " and a Russian "е": once corrected to "the ", Undo gives "tеh" back with the Russian "е".
- In a chat app that puts a longer draft in place of the sent message, press Delete on the keys a few times, send, and press Delete once more: Undo never brings back the letters deleted before the Send, also when the draft is just one letter longer.
- With English and Russian on, type "tеh cat " with a Russian "е" right as the keyboard opens: once "tеh" is corrected to "the", tap Undo: "tеh cat" comes back with the Russian "е"; Backspace right after the correction only deletes the space. Type "кoе–что " with a Latin "o": it becomes "кое-что "; Backspace gives "кoе–что" back with the Latin "o".
- In an app that puts a draft back underlined in its own way where the typed word was, type a word, send it and let the app put the draft back: Undo never takes the draft away.

Watch for:
- A sent message coming back after Undo.
- An Undo that takes back more than one word or the selected text and the word around it.
- Text or the cursor jumping after Undo or Redo.
- A slow key right after a space or a paste in a big text field.
- Undo greyed out after typing in an app that changes text by itself (its own emoji, formatting): it starts again from there, but what is typed after it undoes.
- Undo greyed out too often right after Delete or the arrow keys in fields with corrections off, or after Delete in an editor whose Delete sometimes takes nothing.
- Undo doing nothing in an app that underlines text by itself (some messengers, note apps): expected there; report it if it happens in ordinary fields.
- In an app whose own Delete does nothing, a Delete right before the app sends and puts the draft back without its last character can let Undo bring the sent text back: expected, the keyboard cannot tell this from its own Delete.
- In an editor that says it ended the underlined word but keeps it underlined, Undo may write over that word once, then starts again from there: expected in such editors. In such an editor, the word Delete on the word just typed may do nothing; if the app then sends, Undo may bring that word back: expected, the app's Send leaves what the Delete would have left.
- In a note app, select a word and paste a link whose label is that same word with the app's own Paste (not the keyboard's): Undo may turn the link back into plain text: expected, the keyboard cannot see links.
- Tap the app's Send and press a key in the very same instant (Delete after select all, or the next letter of a word): the word may be typed back in, and Undo may bring the sent text back. Expected: the two would have to land within one screen frame, the editor then reports them as one change, and the keyboard cannot tell them apart.
- An app that puts text in and clears it again within one screen frame, before it reports the change: Redo may put the undone text back into the empty field. Expected: the keyboard never sees the app's text.
- While typing fast, Undo may be greyed out for a moment after a tap whose report reaches the keyboard only after the next key: expected and safe (Undo loses its steps rather than undo the wrong text), and rare.
