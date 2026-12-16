title: A name typed in lower case gives way to the common word one key away
issue: 464
events: word, undo
---
A word the dictionary has only as a name, typed in lower case inside a sentence, no longer counts as a word typed on purpose against a common word one key away: `Ну зоя` becomes `Ну зря` (о and р are neighbours), `I luke it` becomes `I like it`.
At a sentence's start, with a capital, or once you have kept the word in lower case, it is judged as before.

Test:
- In Russian, type `Ну зоя` and press Space. Check that it becomes `Ну зря`.
- In English, type `I luke it `. Check that it becomes `I like it `.
- Type `Ну Зоя ` with the capital: it stays `Зоя`.
- Type `Ну зоя `, press Delete right away to undo, then type `ну зоя ` again: it stays `зоя`.

Watch for:
- A name you typed in lower case that is turned into another word you did not mean.
