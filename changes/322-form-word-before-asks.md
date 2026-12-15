title: A typo is not turned into a form the word before does not take
issue: 322
events: word, undo
---
When the word before asks for one form (an infinitive after `надо`, say) and the closest correction has another (`потестим`), the typo now stays as typed and the word with the asked-for form leads the suggestions. The forms each word takes come from the word pairs of each language, so this works in any language with endings.

Test:
- In Russian, teach the keyboard the word `потестим` (type it, press Space, and keep it).
- Type `Надо потемтит` and press Space. Check that `потемтит` is not changed to `потестим` and that `поместить` is the first suggestion.
- Type `мы потесьим` and press Space. Check that it still becomes `мы потестим`.

Watch for:
- A typo left as typed that was fixed before, with the right word first in the suggestions.
