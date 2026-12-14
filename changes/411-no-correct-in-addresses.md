title: E-mail addresses and links are never auto-corrected, in any text field
issue: 411
events: address_kept
---
An e-mail address or a link typed in an ordinary text field (a web page's text box, a chat) stays exactly as typed. A word right before `@`, or before a period with a letter right after it, is put back as typed, and no word glued after an `@`, a `://` or a period between letters is corrected. A sentence end with a space after the period is corrected as before.
A word corrected at its period may show for a moment: the next letter puts back what you typed.

Test:
- In a browser's text box (not an e-mail field), type an address whose parts look like typos, such as `teh.wrold@helo.cmo`. Check that it stays exactly as typed.
- Type a link such as `htpp://wrold.com/teh` and press Space. Check that nothing in it changes.
- Type `teh. wrold ` and check that both words are still corrected.
- Do the same with the Russian and Hebrew keyboards, such as `првиет.мри@почат.ру`.

Watch for:
- A word inside an address or a link that still changes, or a sentence end that is no longer corrected.