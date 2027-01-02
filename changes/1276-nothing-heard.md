title: Typegrain's recognition asks once more before "Nothing was heard"
issue: 1276
---
In thin or noisy sound, the more accurate of Typegrain's own models could say "Nothing was heard" although you had spoken a whole sentence. Now it looks at the sound once more before it says so, and writes the sentence if it understands it. One or two words alone are not written then, because the model also finds such words in plain noise.

Test:
- Use the more accurate model and play a sentence from another phone's small speaker in a noisy room, then tap Stop: the sentence is written more often than before.
- Tap the microphone and say nothing, next to a fan or to music without singing: it still says "Nothing was heard".

Watch for:
- Words that nobody said, when you were silent.
