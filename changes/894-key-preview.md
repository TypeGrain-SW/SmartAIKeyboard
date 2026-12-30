title: The key preview no longer opens a window for every letter
issue: 894
---
The bubble above a tapped key looks as before, but all bubbles now share one window. Until now every tap opened and closed a small window of its own, which made typing heavier and could freeze the keyboard on an emulator.

Test:
- With "Key preview" on, type quickly on every row: each letter shows in a bubble above its key.
- Hold a letter with more characters: the bubble gives way to them.
- Tap a key of the top row, then at once a button of the app right above the keyboard: the button works.

Watch for:
- A bubble that is cut off at the top row, stays after typing, or stands in the wrong place, also with the phone turned sideways.
