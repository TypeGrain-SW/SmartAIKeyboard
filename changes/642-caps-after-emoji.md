title: A capital letter after . ? ! still comes when emoji follow the punctuation
issue: 642
---
After a sentence end and some emoji ("Привет. 😀 ", "Hi!😀😀 ") the keyboard shifts for the next letter, and the corrector reads it as a sentence start. Emoji with no . ? ! before them do not end a sentence.

Test:
- Type "Привет. " then an emoji, a space, and check Shift is on before the next letter.
- Type "Hi!" then two emoji, a space: Shift is on. Try a skin-tone emoji, a family emoji and a flag.
- Type "hello " then an emoji, a space: Shift stays off.
- Turn off auto-capitalisation, or use a password or URL field: no capital comes.

Watch for:
- A capital after an emoji that follows an abbreviation such as "e.g. ".
