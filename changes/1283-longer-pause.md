title: Voice typing waits while you think, up to fifteen seconds
issue: 1283
---
A pause of five seconds closed the microphone, and the sentence after it was lost. Now voice typing waits fifteen seconds, and does not close while you are just beginning to speak. This is so with Typegrain's own recognition and with the phone's: the phone's recognizer may give up sooner, and is then opened again, twice at most in one silence. If the microphone gives no sound at all, you are still told after five seconds. A phone's recognizer whose service stops after every sentence no longer ends voice typing after the second one.

Test:
- Say a sentence, wait about ten seconds, say another: both are written. Try it with Typegrain's own recognition and with the phone's.
- Say nothing: the listening ends by itself after about fifteen seconds.
- Say a sentence and tap Stop: it ends at once, as before.

Watch for:
- Some phones play a tone each time their recognizer is opened: up to three in one silence.
- Voice typing that stays on next to music or talk.