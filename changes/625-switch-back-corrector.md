title: Switching back to the language you just left no longer reloads its corrections
issue: 625
events: corrector_ready
---
The keyboard keeps the language you used just before loaded, so switching ru -> en -> ru checks the next Russian word at once instead of after a reload of several seconds. Only one such language is kept; it is let go when the phone runs low on memory.

Test:
- In Russian, switch to English, type a word, and switch back to Russian. Type a word with a typo at once (for example `онлацн`) and press Space. Check that it is corrected.
- Switch between three languages (for example ru, en, he) and back. Check that every switch still works and words are corrected once each language is ready.

Watch for:
- The keyboard closing or slowing down on a phone with little memory after switching between languages.
