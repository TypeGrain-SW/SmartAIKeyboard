title: A doubled letter typed once beats a word that drops the first letter
issue: 490
events: word, undo
---
A word with one of two identical letters typed once (`востановить`) could be replaced by a more frequent word that reads its first letter as an extra key (`остановить`). Now such a word never wins over the doubled-letter word: that word goes in, or the typed word stays with it first in the strip.

Test:
- In Russian, type `надо востановить` and press Space. Check that it becomes `надо восстановить`, not `надо остановить`.
- At the start of a message type `Востанови` and press Space. Check that it is not turned into `Останови`, and that `Восстанови` is first in the strip.
- In English, type `the irelevant` and press Space. Check that it becomes `the irrelevant`.

Watch for:
- A word with a stray letter in front (`фпривет`) that is no longer put right.
