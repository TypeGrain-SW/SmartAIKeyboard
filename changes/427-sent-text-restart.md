title: A message sent in a chat app that restarts its field is learned from
issue: 427
---
Many chat apps empty their field after Send and restart it. The keyboard then lost the message it had just seen: it learned nothing from it, and the debug log showed the sent text as empty. Now the keyboard keeps the last text of the same field across the restart, logs it once as sent and learns from it. Another field or app still starts with nothing.

Test:
- With Debug mode on, send a few messages in your chat apps: each one has a `text` event with why `sent` that holds the message.
- Type in one field, switch to another field or app and type there: nothing from the first field shows up in the second one's `text` events.
- Turn incognito on and send a message: no `text` event is logged for it.

Watch for:
- A `text` event with why `sent` and no text right after a `field` event with `restarting: true`.
- A message logged as sent twice, or logged in another field or app.
