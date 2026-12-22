title: My sounds: messages are no longer hidden behind the keyboard
issue: 691
events: settings_my_sounds
---
In My sounds, a message such as "No sounds were found in the recording" could land behind the keyboard at the bottom of the page, so after Stop it looked as if nothing had happened. The page now moves so that each new message is in view, and TalkBack reads it out. New sounds are shown from the top of the page.

Test:
- Open Settings > Sound & vibration > My sounds with at least one saved pack. Tap Record, stay silent for a few seconds, then tap Stop: the message is in view above the keyboard.
- Record a few taps and tap Stop: "... sounds found" is in view at the top. Save them: "Saved" is in view.
- Do the same with TalkBack on: each message is read out. The seconds of the recording are not.

Watch for:
- The page moving when there is no new message.
