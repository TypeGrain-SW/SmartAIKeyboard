title: Picking a skin no longer freezes Keys & look; the preview shows it at once
issue: 622
events: settings_keys
---
A tap on a skin card only moves the outline: the other cards and their backgrounds are no longer drawn again, so the page stays responsive and the keyboard above shows the new skin right away.
The first time a skin is shown there, its background's pattern is drawn in the background and fills in a moment after its colors.

Test:
- Open Keys & look and tap several skin cards one after another, quickly.
- After each tap, check that the keyboard at the top shows the skin just tapped, not the one before.
- Check that only the tapped card is outlined, and that scrolling the page right after a tap is smooth.

Watch for:
- A card left outlined after another skin was picked, or no card outlined.
- A card that looks different from before (its keys, letters or background).
- A preview background that stays plain and never gets its pattern.
