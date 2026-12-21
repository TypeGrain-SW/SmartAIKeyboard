title: At a sentence start, a two-letter abbreviation no longer beats a far more common word
issue: 605
---
When the keyboard capitalises the start of a sentence, that capital no longer counts for an abbreviation. A two-letter abbreviation with a capital first letter only, such as `Тв`, now becomes a far more common word one key away, such as `Ты`, with `ТВ` offered above the keyboard. This also holds after you have changed `ТВ` to `Ты` by hand. Abbreviations typed in capitals, such as `ТВ` and `ИИ`, and a capital you type with Shift, stay as typed.

Test:
- In Russian, start a sentence with `тв` (the keyboard capitalises it) and press Space. Check for `Ты`, with `ТВ` above the keyboard.
- Start a sentence with `ТВ` and with `ИИ` typed in capitals, each followed by Space. Check that both stay as typed.
- Turn off "Capitalize the start of sentences". In English, type `un` with Shift on the first letter at the start of a field, and press Space. Check for `UN`.
- Type `Wait... yhe` and press Space. Check for `Wait... the`.

Watch for:
- An abbreviation you meant at the start of a sentence changed into a common word: `Ии` now becomes `Им`, and English `Un` becomes `In`.
