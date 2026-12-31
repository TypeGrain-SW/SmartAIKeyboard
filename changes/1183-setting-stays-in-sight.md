title: A setting opened from the search stays in sight
issue: 1183
events: settings_models, settings_learned_words
---
A setting opened from the search in Settings, or from a tip, keeps its place on the screen while the rest of its page
still loads. On Models it could lose its mark or move away when the list of models arrived.

Test:
- On a slow connection, search Settings for "filters" and open the result on Models: the button stays marked.
- Search for "removed" and open the list of removed words: it stays in place while your words load.
Watch for:
- A page that scrolls by itself while you scroll it.
