title: Switching back to the language you just left no longer reloads its corrections
issue: 625
---
On a phone with enough memory, the keyboard keeps the language you used just before loaded, so switching ru -> en -> ru checks the next Russian word at once instead of after a reload of several seconds. Only one such language is kept. Phones with little memory keep none and load it again as before.

Test:
- In Russian, switch to English, type a word, and switch back to Russian. Type a word with a typo at once (for example `онлацн`) and press Space. Check that it is corrected.
- Switch between three languages (for example ru, en, he) and back. Check that every switch still works and words are corrected once each language is ready.

Watch for:
- The keyboard closing or slowing down after switching between languages.
- On some phones the switch back may still take a few seconds: they have too little memory to keep a second language.
