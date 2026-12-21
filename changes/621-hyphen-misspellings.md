title: Particles joined by a hyphen are put right: всё-же becomes всё же
issue: 621
---
The Russian dictionary had misspellings such as `всё-же`, `так-ли`, `где-угодно` and `всего-лишь` as words. They are no longer offered or put in: typing one puts back the space (`всё же`), `что-бы` becomes `чтобы`, and `всеже` typed together becomes `все же` instead of `все-же`.
For a typo two slips or more from any of the 43 such misspellings (the older `потому-что`, `все-равно`, ... too), the two words are offered and never put in, and a word that scores below them is not put in either.

Test:
- In Russian, type `всё-же` and press Space. Check that it becomes `всё же`.
- Type `как всеже` and press Space. Check for `как все же`.
- Type `как вмежн`. Check that it stays, `всё же` is on the strip and nothing has a hyphen before `же`.

Watch for:
- A real hyphenated word (`кое-что`, `всё-таки`, `из-за`, `г-же`) that is changed or no longer offered.
- A typo that used to be fixed and now stays, with two words such as `было бы` first on the strip.
