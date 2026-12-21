title: A word as long as you typed wins over a longer form with an ending you never typed
issue: 576
---
When a typo reads equally well as a word of the length you typed and as the same word with one letter more at its end, the longer form no longer wins just because it is more common or you use it often: the letter you never typed counts as a missed key press. So `обычных клпвиаьур` becomes `обычных клавиатур`, not `клавиатуры`. A form the word before clearly asks for still wins: `на клпвиаьур` becomes `на клавиатуре`. The same rule works in every language.

Test:
- In Russian, type `обычных клпвиаьур` and press Space. Check for `обычных клавиатур`.
- Type `на клпвиаьур` and press Space. Check for `на клавиатуре`.
- Type `все нлрм` and press Space. Check for `все норм`.

Watch for:
- A word you meant with its last letter missed now left one letter short.
- A word typed in full changed into a longer form of itself.
