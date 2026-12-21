title: Internal: a dictionary takes less memory (compact word index)
issue: 644
---
An internal change with nothing new to see: the corrector's word lookup is stored as plain numbers, so a loaded Russian dictionary takes about 13 MB less memory and an English one about 7 MB less, and a word list loads a little faster. Corrections and suggestions are exactly the same.

Test:
- Type in Russian and English as usual, and switch between them. Check that corrections and suggestions behave as before.

Watch for:
- A word the keyboard knew that is now underlined or changed.
- A language that now loads more slowly after a switch.
