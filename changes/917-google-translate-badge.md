title: Google Translate's badge next to its translations
issue: 917
events: translate, tool_translate
---
A translation made with Google's language packs now has Google's own "powered by Google Translate" badge under it, as Google's rules ask. The AI model's translations and Morse code have none. When you type a text to translate, the button says "Translate with Google" if Google's packs will translate it.
The labels of the panels' colored buttons (Use, Insert, Translate) and the copied text offered on the toolbar no longer touch the edges.
The Open source page also credits LLVM, whose code is in the libraries for the phone's NPU.

Test:
- Open Translate on Fast with a pair like English to Russian: the badge is at the right end of the line under the answer, and it stays after Copy and Use.
- Switch to AI, or pick Morse code: the badge is gone.
- Tap Type on Fast: the button says Translate with Google. On AI it says Translate.
- Change to a light theme, a dark one and a colored one: the badge can be read on each.

Watch for:
- A badge under an answer of the AI model, or none under Google's.
- The line under the answer running into the badge.
