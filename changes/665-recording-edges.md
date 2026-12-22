title: My sounds: the microphone's start click and the tap on Stop are left out
issue: 665
events: settings_my_sounds
---
A recording in My sounds no longer counts the click of the microphone starting, or your tap on Stop, as sounds. So the last three sounds you played are the ones put on Space, Enter and Delete. When nothing was played, the screen says that no sounds were found. Sound files you pick are read whole, as before.

Test:
- Open Settings > Sound & vibration > My sounds. Tap Record, tap a table or a real keyboard 6 times with a pause between taps, then tap Stop. Check that 6 sounds are listed, with the last three on Space, Enter and Delete, and that none of them is your tap on Stop.
- Tap Record, wait 3 seconds in silence, then tap Stop. Check that the screen says no sounds were found.
- Make your last sound about half a second before you tap Stop. Check that it is still in the list.
- Tap Stop just as the seconds change. Check that one tap is enough.
- Pick a sound file. Check that its sounds are found as before, also one right at its start.

Watch for:
- A first sound missing when it is played right after Record: the first 0.15 seconds are left out.
- With TalkBack on, the double tap on Stop is still heard: remove it from the list.
