title: Particles joined by a hyphen are put right: всё-же becomes всё же
issue: 621
---
The Russian dictionary had misspellings such as `всё-же`, `что-бы`, `так-ли` and `всего-лишь` as words. They are no longer offered or put in: typing one puts back the space (`всё же`), and `всеже` typed together becomes `все же` instead of `все-же`.
Where the strip offered such a misspelling for a typo two slips away, it now offers the two words.

Test:
- In Russian, type `всё-же` and press Space. Check that it becomes `всё же`.
- Type `как всеже` and press Space. Check for `как все же`.
- Type `как вмежн`. Check that `всё же` is on the strip and nothing has a hyphen before `же`.

Watch for:
- A real hyphenated word (`кое-что`, `всё-таки`, `из-за`, `г-же`) that is changed or no longer offered.
