title: The keyboard's entrance plays once per opening and always ends by itself
issue: 331
---
A tap in the field, or an app restarting its field, no longer plays the entrance again on a keyboard already shown.
An entrance whose first frame comes late now plays to its end instead of being cut short.

Test:
- Open a chat in Telegram, tap the message field, then tap it again a few times while the keyboard is shown.
- In Instagram, open a comment or a direct message field, close the keyboard and open it again.
- Repeat with the entrance animation on, and once with Settings > Developer options > Animator duration scale at 5x.

Watch for:
- Keys that vanish and snap back in while the keyboard was already shown.
- Keys left half drawn or faded after the keyboard opens.
- entrance_stall lines in a debug log: they now say whether the animation started, was running, and was on screen.
