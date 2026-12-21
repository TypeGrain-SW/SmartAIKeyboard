title: A capital letter after . ? ! still comes when emoji follow the punctuation
issue: 642
pr: 646
---
After a sentence end and some emoji ("Привет. 😀 ", "Hi!😀😀 ", "(Ура! 😀) ") the keyboard shifts for the next letter, also when you come back to a field, paste or undo, and the corrector reads it as a sentence start. Emoji at the start of a line or field leave it a sentence start. Emoji after a word with no . ? ! do not end a sentence.

Test:
- Type "Привет. " then an emoji, a space, and check Shift is on before the next letter.
- Type "Hi!" then two emoji, a space: Shift is on. Try a skin-tone emoji, a family emoji, a flag, a heart with a variation selector, and an emoji inside brackets or quotes.
- Type "hello " then an emoji, a space: Shift stays off.
- Leave a field holding "Привет. 😀 " and come back to it: Shift is on.
- Turn off auto-capitalisation, or use a password or URL field: no capital comes.

Watch for:
- A capital after an emoji that follows an abbreviation such as "e.g. ".
