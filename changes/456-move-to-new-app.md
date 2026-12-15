title: Move now: the old Typegrain moves your words and settings to the new one
issue: 456
events: app_move
---
The old Typegrain's last version offers Move now at the top of Settings: it installs the new Typegrain, checks it is ours, and hands it your words, Never suggest words and settings.
The new Typegrain takes them only from the old app signed with our key, opens the keyboard settings to turn it on, and asks to remove the old app.
Tokens, AI models and your OK to send typed words or the full log do not move: the new app asks again.
It refuses a second move, and a move onto a new app that already has words of its own.

Test:
- On a phone with the old Typegrain, install the bridge build over it, open Settings and tap Move now.
- Confirm the install, turn the new Typegrain on, then check your saved words, Never suggest words and theme.
- Say OK to removing the old app; open the new one again: it does not ask any more.

Watch for:
- Move now stuck on a line under the button, or an error there.
- Words or settings missing in the new app after the move.
