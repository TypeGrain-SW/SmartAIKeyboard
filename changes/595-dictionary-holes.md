title: More Russian word forms the dictionary was missing
issue: 595
---
The Russian dictionary now has every form of `скин` (`скинах`, `скинам`, `скинами`) and of the verb `влиться` (`вольются`, `вольюсь`, `вольётесь`, `влившийся`, ...). A typo of one of them used to become another word: `мкинах` turned into `руинах`. Now it becomes `скинах`, and `аольются` is no longer pushed into `сольются`: `вольются` is on the suggestion strip.

Test:
- In Russian, type `мкинах` and press Space. Check for `скинах`.
- Type `аольются` and press Space. Check that it stays and `вольются` is on the strip.
- Type `сольются` and press Space. Check that it stays as typed.

Watch for:
- A word you typed right changed into a rare form of `скин` or `влиться`.
