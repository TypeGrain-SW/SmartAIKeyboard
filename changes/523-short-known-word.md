title: A known short word is not completed on context alone
issue: 523
---
A dictionary word of three letters or more, typed letter for letter, is no longer replaced by a longer word that only adds a letter at its end, as long as it fits after the word before: after `на`, `сво` stays `сво`. A word that does not fit there is still read as the longer word with its last letter lost: `наша школ` becomes `наша школа`. So does a word after a word that all but names the longer one: `заключил пар` becomes `заключил пари`. Once you have written the longer word after that word yourself, it goes in. The same in every language.

Test:
- In Russian, type `на сво` and press Space. Check for `на сво`.
- Type `наша школ` and press Space. Check for `наша школа`.
- In English, type `and rim` and press Space. Check for `and rim`.
- Type `the wor` and press Space. Check for `the word`.

Watch for:
- A short word you typed in full changed into a longer one.
- A word whose last letter you really missed now left as typed.
