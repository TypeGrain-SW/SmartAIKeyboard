title: Hold Space and slide up or down to move between lines
issue: 402
---
Hold the space bar, then slide up or down by about one key height to move one line.
Slide sideways to move by character. Both directions use the same cursor tick setting.

Test:
- In a note with several lines, type a word in the middle line. Hold Space for a moment, slide up one key height, then down again. Check that the word stays as typed and releasing adds no space.
- Slide mostly sideways with a slight upward tilt. Check that the cursor moves by character and stays on the line. Try Undo and Redo to check that only text edits are undone.
- Turn off “Tick while moving the cursor” and repeat. Both directions should move silently after the hold.
- In a single-line search field, hold Space and slide straight up and down. Check that there is no tick, focus, text and cursor stay in place, and releasing types one space. Sliding sideways there still moves by character.
- Hold Space without moving and release for one space. Swipe quickly sideways to switch languages.
- Turn off “Hold space and slide to move the cursor” in Typing. Check that neither direction moves the cursor and a quick language swipe still works.
