title: The consent texts say what is built from the logs
issue: 1179
pr: 1223
events: log_start
---
Where you agree to send logs, the app now says that a model of typing is built from them: numbers only, no text, kept after the logs are deleted. If you had agreed before, it asks you once more, and sends nothing until you answer.

The privacy policy is now version 1.1: it also covers the website, voice typing, the downloads of language packs and speech models, and has new addresses, privacy@typegrain-sw.com and support@typegrain-sw.com. The terms of use are version 1.1 too.

Test:
- With Anonymous typing stats already on, update and open Settings > Help & feedback: it asks again and shows the new paragraph. Keep it on, or Turn it off.
- On a fresh install, the first steps show the paragraph on the page Help the keyboard get better, and nothing is ticked.

Watch for:
- A text cut off, or a button you cannot reach, with a large font or in Hebrew.