title: Speech models can be downloaded
issue: 997
events: settings_voice
---
Settings > Voice typing now downloads Typegrain's own speech models. Tap "Show what can be downloaded", then Download on a model. A broken download goes on where it stopped, downloads wait for Wi-Fi as on the Downloads page, and Remove deletes a model. After a download, Typegrain's own recognition listens for that model's languages, and your phone's recognizer for the others. You can switch back on the same page. When there is not enough room, the card says how much is missing; when the models cannot be had right now, the page says so. When a newer version of a model you have is published, its card offers Update. Typegrain's own recognition gets the sound itself, so the page about the microphone comes once more, with its own text, before it listens for the first time; until you agree there, Settings > Voice typing says that it is not set up yet, with a button to do it.

Test:
- Open Settings > Voice typing and tap "Show what can be downloaded".
- Download a model, turn off the connection in the middle, then tap Retry: it goes on, not from the start.
- Tap the microphone with a keyboard of the model's language: the page about the microphone says that Typegrain itself turns the audio into text. Agree and speak, then choose the phone's recognizer again.
- Tap Remove on the model.
