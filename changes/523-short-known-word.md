title: A known short word is not completed on context alone
issue: 523
---
A dictionary word of three letters or more, typed letter for letter, is no longer replaced by a longer word that only adds a letter at its end because the word before asks for it: after `на`, `сво` stays `сво`. Once you have written the longer word after that word yourself, it goes in as before. The same in every language.

Test:
- In Russian, type `на сво` and press Space. Check for `на сво`.
- In English, type `and rim` and press Space. Check for `and rim`.
- Type `с сво` and press Space. Check for `с сво`.
- Type `можн`, which is no word, and press Space. Check for `можно`: a lost last letter is still put back there.

Watch for:
- A short word you typed in full changed into a longer one.
- A word whose last letter you really missed now left as typed.
