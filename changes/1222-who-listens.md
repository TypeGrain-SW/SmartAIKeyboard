title: Voice typing says who listens, and when the phone's recognizer does not answer
issue: 1222
---
While you speak, the panel names the recognizer: the phone's own one by its app, for example Google, or Typegrain. It also says whether the sound stays on the phone. When the phone's speech service goes away, the keyboard opens it again once by itself. When the phone's recognizer got sound twice in a row and wrote nothing, the panel says that it does not answer. If Typegrain's own model for the language is on the phone, a button switches to it and listens at once. With Typegrain's recognition, what you said is written to the end after Stop and when another app takes the microphone; if something is missing, the panel says so. Speech that starts late is no longer cut off before its first words appear. Dictation goes on when the app changes its Enter key or the phone is turned. You can close the panel after Stop: the last words are still written, unless you type or move the cursor first. Speech that brings no text, such as a TV, ends the listening after about 20 seconds. Words on your Never suggest list are no longer put in by Typegrain's own recognition.

Test:
- Tap the microphone and speak: the line at the bottom names the recognizer.
- Tap the microphone and say nothing, twice: it says "Nothing was heard" both times.
- Hold the comma, press another key with a second finger, then let go of the comma: nothing listens.
- With Typegrain's recognition, wait four seconds, then speak: it goes on listening and writes what you say.
- Tap Stop right after the last word: the last word is written too.
- Dictate two sentences in a chat, and turn the phone meanwhile: it goes on.
- Tap Stop after a long sentence, then ABC at once: the sentence still appears.
- Dictate, tap Stop, then Fix errors at once: "Fixed · Undo" stays, and its Undo works.

Watch for:
- "The phone's recognizer does not answer" although you said nothing.
