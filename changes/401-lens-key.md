title: Lens mode for low vision
issue: 401
events: lens, tool_lens, settings_keys
---
A new Lens tool in the tools panel turns lens mode on and off; it can be pinned to the toolbar, where a tap switches it too. In lens mode, touch the keys and move the finger: the key under the finger is in focus and follows it one to one, and a lens above the finger shows the keys around it at twice their size with that key outlined. Near the top rows, where there is no room above, the lens moves beside the finger.
Lift to type the key in focus as its tap (same sound and vibration). Hold a key for the long-press time: its extra characters open, picked the same way (slide to one, lift); lifting away from them, or above the keyboard, types nothing. Swipes and other gestures are off in lens mode. The emoji key stays, and can be picked with the lens.
Keys & look > Size has a new "Lens for low vision" part: "Lens above the finger" sets how far above the finger the lens is (0 to 96 dp, 24 dp by default), and "Speak the key in focus" (off by default) says the key in focus aloud in the keyboard's language, says when the extra characters open and names each one. Nothing is said in password fields. With TalkBack's explore by touch on, lens mode stays out of the way and the keys work as TalkBack expects.

Test:
- Open the tools panel and tap Lens: the tile fills; tap it again: off. Pin it, tap its toolbar button: lens mode switches; with TalkBack, the button and the tile are read as on or off.
- In lens mode, touch a letter and slide slowly over the keys: the outline follows the finger key by key, with a light tick each time; the lens stays above the finger. Lift on a letter: it is typed once.
- Touch a top-row letter: the lens is beside the finger, not under it.
- Pick Shift, Delete, space, Enter, emoji, a digit, a period and the 123 key with the lens: each acts as its tap.
- Hold "e" or "c": its extra characters open; slide to one and lift: it is typed. Hold again and lift on the key itself or away from them: nothing typed.
- Slide along the space bar and from Delete to the left: no cursor moves, no words deleted; the key under the finger at the lift is typed.
- Move the "Lens above the finger" slider: the lens is higher or lower above the finger at the next touch.
- Turn "Speak the key in focus" on: each key is said as the focus reaches it, in English, Russian and Hebrew; "Extra characters open" and each extra after a hold. In a password field: nothing is said.
- Turn TalkBack on: the keys work with explore by touch as without lens mode.

Watch for:
- The finger covering the lens, or the lens hiding the key you need: try another offset.
- A key typed twice, or typed after a cancel.
- Speech lagging behind the finger, or speech in a password field.
