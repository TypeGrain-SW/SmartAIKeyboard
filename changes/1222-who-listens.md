title: Voice typing says who listens, and when the phone's recognizer does not answer
issue: 1222
---
While you speak, the panel names the recognizer: the phone's own one by its app, for example Google, or Typegrain. It also says whether the sound stays on the phone. When the phone's speech service goes away, the keyboard opens it again once by itself. When the phone's recognizer got sound twice in a row and wrote nothing, the panel says that it does not answer. If Typegrain's own model for the language is on the phone, a button switches to it and listens at once. With Typegrain's recognition, what you said is written to the end after Stop and when another app takes the microphone; if something is missing, the panel says so. Speech that starts late is no longer cut off before its first words appear.

Test:
- Tap the microphone and speak: the line at the bottom names the recognizer.
- Tap the microphone and say nothing, twice: it says "Nothing was heard" both times.
- Hold the comma, press another key with a second finger, then let go of the comma: nothing listens.
- With Typegrain's recognition, wait four seconds, then speak: it goes on listening and writes what you say.
- Tap Stop right after the last word: the last word is written too.

Watch for:
- "The phone's recognizer does not answer" although you said nothing.
