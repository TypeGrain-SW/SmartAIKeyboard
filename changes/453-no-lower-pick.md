title: A typo is not put in as a word that a better one outscores
issue: 453
events: word, undo
---
A word one far key away (`ללכת` for `ללכט`) could lead the suggestions while a lower-scored word two slips away (`ללכוד`) replaced the typo. Now the better word goes in, or the typo stays when no word is clear. This works the same in every language.

Test:
- In Hebrew, type `אפשר ללכט` and press Space. Check that it becomes `אפשר ללכת`.

Watch for:
- A typo replaced by a word one far key away where a closer word was meant.
