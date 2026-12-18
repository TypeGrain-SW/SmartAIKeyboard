title: The keyboard learns only from real typos you fix, not from words you swap or finish
issue: 475
events: learn_fix
---
A word you change for another short word, finish by hand, or a letter you type into a word through the cursor no longer counts as a typo the keyboard missed. Letters are learned as mixed up only on neighbouring keys, and auto-correction slowly becomes less bold again as you type.
Models learned before forget their mixed-up letters of far-apart keys and their swaps of one letter for another when they load.

Test:
- In Russian, type `я т тебя`, then change `т` to `и` by hand and send. Repeat. Type `Т` at the start of a sentence: check that it stays `Т`.
- Type `толь`, finish it to `только` by hand and send a few times. Check that typos are not corrected more boldly than before.
- Type `тв`, fix it to `ты` by hand and send: `тв` is still offered as `ты` next time.

Watch for:
- A typo you keep fixing by hand that the keyboard stops learning.
