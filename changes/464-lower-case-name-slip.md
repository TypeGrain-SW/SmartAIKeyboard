title: A name typed in lower case gives way to the common word one key away
issue: 464
events: word, undo
---
A word the dictionary has only as a name, typed in lower case inside a sentence, no longer counts as a word typed on purpose against a common word one key away: `Ну зоя` becomes `Ну зря` (о and р are neighbours), `talk to jim` becomes `talk to him`.
At a sentence's start, with a capital, or with Capitalize names off, it is judged as before; undo the change once and the word stays in lower case from then on, no longer capitalised.
Only English and Russian have a names list today; other languages, Hebrew included, are unchanged.

Test:
- In Russian, type `Ну зоя` and press Space. Check that it becomes `Ну зря`.
- In English, type `talk to jim `. Check that it becomes `talk to him `.
- Type `Ну Зоя ` with the capital: it stays `Зоя`.
- Type `Ну зоя `, press Delete right away to undo, then type `ну зоя ` again: it stays `зоя`, without a capital.
- Turn Capitalize names off and type `ну зоя `: it stays `зоя`.

Watch for:
- A name you typed in lower case that is turned into another word you did not mean.
