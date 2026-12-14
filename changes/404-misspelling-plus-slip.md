title: A common misspelling typed with one more slip is still put right
issue: 404
---
A known misspelling such as `вобщем` or `recieve` is put right even when one letter of it also hits a neighbouring key. `Аобщем` becomes `В общем`, and `recueve` becomes `receive`. The misspelling itself is never offered, and a real word one key away from a misspelling, such as `slot`, stays as typed.

Test:
- Type `Аобщем` in Russian at the start of a message and press Space. Check that it becomes `В общем`.
- Type `recueve` in English and press Space. Check that it becomes `receive`.
- Type `slot` in English and press Space. Check that it stays `slot`.
