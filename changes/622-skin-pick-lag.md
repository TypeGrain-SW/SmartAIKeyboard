title: Picking a skin no longer freezes Keys & look; the preview shows it at once
issue: 622
events: settings_keys
---
A tap on a skin card only moves the outline: the other cards and their backgrounds are no longer drawn again, so the page stays responsive and the keyboard above shows the new skin right away.
When the preview's background pattern is not ready for that skin and size (the first time, or after a few other skins or heights), it is drawn in the background: the skin's colors show at once and the pattern fills in a moment later. While the height is dragged or skins are tapped quickly, only the latest one is drawn.
The cards' keys follow the "Realistic mechanical keycaps" switch, and a skin's font downloaded on the page shows on every card in that font.

Test:
- Open Keys & look and tap several skin cards one after another, quickly.
- After each tap, check that the keyboard at the top shows the skin just tapped, not the one before, and that its pattern fills in within a moment.
- Drag the keyboard height slider back and forth with a skin on: the pattern fills in soon after you let go.
- Check that only the tapped card is outlined, and that scrolling the page right after a tap is smooth.
- Turn "Realistic mechanical keycaps" on and off: the cards' keys change with it, and the outline stays.
- Tap a skin whose font is not on the phone yet, then quickly another one: once the font is downloaded, the first card's letters change to it.

Watch for:
- A card left outlined after another skin was picked, or no card outlined.
- A card that looks different from before (its keys, letters or background).
- A preview background that stays plain and never gets its pattern.
- A preview pattern of the wrong size (stretched, cut off or shifted) after the height changed.
