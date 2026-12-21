title: Toolbar buttons: pick the tools on the bar and their order in Settings
issue: 24
events: settings_toolbar_buttons
---
Settings > Typing > Toolbar buttons lists every tool of the tools panel. A switch puts a tool on the bar or takes it off, and the arrows move it up or down. The bar holds up to 5 tools, and Reset to default brings back the default ones.
It is the same list as touching and holding a tile in the tools panel, so a change in one place shows in the other.

Test:
- Open Settings > Typing > Toolbar buttons. Turn Translate off and Edit text on, then open the keyboard's tool row (grid button): Edit text is last, Translate is gone.
- Move Clipboard to the top with its up arrow, and check the tool row's order.
- With 5 tools on the bar, turn on a sixth: it stays off and the page says the bar is full.
- In the tools panel, touch and hold a tool to pin it, then come back to the page: it is on the bar there.
- With TalkBack on, a row reads the tool, "on the bar, 2 of 5" or "not on the bar"; its actions have Move up and Move down.
- Tap Reset to default.

Watch for:
- The page and the tools panel showing different pins.
- A tool dropped from the bar without being turned off.
