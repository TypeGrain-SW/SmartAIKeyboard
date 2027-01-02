title: Speech models can be downloaded
issue: 997
events: settings_voice
---
Settings > Voice typing now downloads Typegrain's own speech models. Tap "Show what can be downloaded", then Download on a model. A broken download goes on where it stopped, downloads wait for Wi-Fi as on the Downloads page, and Remove deletes a model. After a download, Typegrain's own recognition listens for that model's languages, and your phone's recognizer for the others. You can switch back on the same page. When there is not enough room, the card says how much is missing; when the models cannot be had right now, the page says so.

Test:
- Open Settings > Voice typing and tap "Show what can be downloaded".
- Download a model, turn off the connection in the middle, then tap Retry: it goes on, not from the start.
- Speak in the model's language with the microphone key, then choose the phone's recognizer again.
- Tap Remove on the model.
