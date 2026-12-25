title: A tap at the end of the word you are typing no longer doubles the word
issue: 820
---
Some apps end the word being typed when you tap in the text, web pages most likely. If you tapped right at the end of that word and typed the next letter before the app's news of the tap reached the keyboard, the whole word went in a second time ("one twoxtwoxq"). Delete, Space and a suggestion did the same. Now the keyboard marks the word it is typing again before each key, without asking the app anything more. The word stays there once, and the key acts on it as if there had been no tap.

Test:
- In a browser's text box and in a chat app, type a word, tap right at its end and type a letter at once: the letter joins the word, which is there once.
- Do the same with Delete, Space and a suggestion: the word is there once.
- Tap in the middle of the word you are typing and type a letter at once: no letters are doubled.

Watch for:
- A word that appears twice after a tap.
- A letter that lands at the end of the word when you tapped elsewhere and waited a moment before typing.
