title: A space typed for a letter is joined back even with one more slip in the word
issue: 499, 507
events: merge
---
A word broken by a space pressed instead of a letter is joined back when it also has one more slip: `ан мауия` becomes `анимация`, and a long word may have two (`пол зрвптеля` becomes `пользователя`). When the first part was already corrected on its own, the join starts from that correction: `Но ро ом` becomes `Но потом`, not `ромом`. Two real words typed apart stay apart.

Test:
- Type `ан мауия` in Russian and press Space. Check that it becomes `анимация`, and that Backspace puts back `ан мауия`.
- Type `Но ро`, press Space (it becomes `Но по`), then type `ом` and press Space. Check that it becomes `Но потом`.
- Type `в егда` and `о крытия`. Check that they still become `всегда` and `открытия`.

Watch for:
- Two words typed apart on purpose that are joined into one word.
