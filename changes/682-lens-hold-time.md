title: Lens mode has its own hold time, 1 second at first
issue: 682
events: lens, settings_keys
---
In lens mode a key's extra characters now open after the finger rests on it for 1 second, not after the ordinary long-press time (300 ms), which is too short while reading. Keys & look > Size > Lens for low vision has a new slider, "Hold time in lens mode", from 0.5 to 3.0 seconds. The Long-press time under Typing no longer changes the lens.

Test:
- Turn lens mode on (the Lens tool) and hold "e": its extra characters open after about a second.
- Hold a key for less than a second and slide to the next one: the count starts again there.
- Rest on a key with a slightly shaking finger: the characters still open on time.
- Set the slider to 0.5 s and to 3.0 s, and hold a key again.
- Turn lens mode off: a long press is as quick as before.

Watch for:
- Extra characters opening while you only read the keys: raise the time.
