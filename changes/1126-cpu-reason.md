title: On-device AI says why a device cannot run the model
issue: 1126
---
A device whose processor lacks an instruction the model needs was told it needs Android 14 and a 64-bit processor, though it had both. Each reason now has its own sentence (Android version, processor type, processor too old, engine not loaded), and such a device is not offered the model download.

Test:
- On a device that can run the model: Settings > On-device AI and Models look and work as before.
- On the tablet that showed the wrong message: On-device AI says its processor is too old, and Models and Downloads offer no download.

Watch for:
- A device that ran the model before and is now told it cannot.
