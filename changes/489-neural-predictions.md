title: Neural predictions: next words from the whole sentence, and a re-check when it ends
issue: 489, 495
events: nlm_predict, nlm_pick, nlm_recheck
---
Debug builds: a small on-phone neural model (English, Russian, Hebrew) suggests the next word from the sentence typed so far, orders the strip's alternatives, and learns your words. At the end of a sentence it may offer one fix for an earlier word, on the left of the strip.

Test:
- Settings > Autocorrect: turn on Neural predictions (on by default in debug builds).
- Type "thank " and see "you" in the middle of the strip; tap it: it goes in with a space.
- Type a sentence in Russian and in Hebrew and check that the next words fit it.
- Type "I will see yon tomorrow." and look for the re-check offer on the left; tap it and check that only that word changed.
- Type a word of your own a few times in sentences, then start the same sentence again: it should come up.
- Turn the switch off: the strip is empty between words again.

Watch for:
- A slow strip or slow keys after a space.
- A re-check offer that would make a right sentence wrong.
- What Space puts in changing because of the model (it must not).
