title: Typos in a message written in capitals are corrected
issue: 1262
---
A word in capitals used to be left alone always, as if it were an abbreviation. Now, when the word before it is an ordinary word of two or more letters, in capitals too, a clear typo is put right, in capitals. Abbreviations, words shorter than five letters and a single word in capitals between ordinary words stay as typed, and so do the first word of a message and a word after a word of one letter ("Я ПРИВКТ", "I HRLLO") or after a known abbreviation ("US", "IT").

Test:
- Turn on Caps Lock and type "ВСЕМ ПРИВКТ " in Russian: "ВСЕМ ПРИВЕТ".
- In English type "SAY HRLLO ": "SAY HELLO".
- Type "say HRLLO ": the word in capitals stays.

Watch for:
- A name or an abbreviation in a message in capitals that is changed into another word.
