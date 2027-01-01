title: The consent texts say what is built from the logs
issue: 1179
pr: 1223
events: log_start
---
Where you agree to send logs, the app now says that a model of typing is built from them: numbers only, no text, kept after the logs are deleted. If you had agreed before, it asks you once more, and sends nothing until you answer.

Test:
- With Anonymous typing stats already on, update and open Settings > Help & feedback: it asks again and shows the new paragraph. Keep it on, or Turn it off.
- On a fresh install, the first steps show the paragraph on the page Help the keyboard get better, and nothing is ticked.

Watch for:
- A text cut off, or a button you cannot reach, with a large font or in Hebrew.