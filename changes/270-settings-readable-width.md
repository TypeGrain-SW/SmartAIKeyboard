title: Settings keep a readable width on tablets, and row texts stop before the arrow
issue: 270, 271
events: settings_about, settings_help
---
On a tablet every Settings page keeps its content at a readable width, centred, instead of lines across the whole screen. Phones look as before.
In the rows that open a page or a link, the description stops a clear gap before the arrow at the row's end, also in Hebrew and with a large font.

Test:
- On a tablet turned sideways, open Settings, then About: the rows and text sit in a centred column.
- On a phone, open Settings: the descriptions under Themes, Background and Keys & look end well before the arrow.
- Set the app language to Hebrew: the descriptions end well before the arrow on the left.

Watch for:
- A page on a tablet whose content still runs edge to edge.
