title: More common misspellings are corrected and never offered
issue: 445
---
After `через` the strip no longer offers the misspelling `черезвычайно`; typing it puts in `чрезвычайно`.
About 100 more misspellings found in the Russian and English word lists are handled the same way, such as `обьяснить`, `удасться`, `remeber` and `dissapointed`.

Test:
- Type `через` in Russian. Check that the strip does not offer `черезвычайно`.
- Type `черезвычайно` and press Space. Check that it becomes `чрезвычайно`.
- Type `remeber` in English and press Space. Check that it becomes `remember`.

Watch for:
- A real word that is changed or no longer offered.
- A misspelling still shown in the suggestion strip.
