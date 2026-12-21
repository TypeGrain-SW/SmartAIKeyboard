title: A word with its last letter lost is put right after the word before
issue: 110
---
Some short dictionary entries are really common words with their last letter lost, like `теб`, `понравилс` or `wil`. After a word that asks for the full word, they now become that word, as other words with their last letter lost already did: `у теб` becomes `у тебя`, `I wil` becomes `I will`. A short word that fits where it is still stays, as before (#523): `на сво` stays `на сво`. The same in every language.

Test:
- In Russian, type `у теб` and press Space. Check for `у тебя`.
- Type `тебе понравилс` and press Space. Check for `тебе понравился`.
- In English, type `I wil` and press Space. Check for `I will`.
- Type `на сво` and press Space. Check that it stays `на сво`.

Watch for:
- A short word you typed in full changed into a longer one.
- A word with its last letter lost still left as typed after a word that asks for it.
