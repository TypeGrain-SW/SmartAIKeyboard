title: Letters typed right after two Deletes stay one word when the app reports late
issue: 877
events: word_moved, learn_fix
---
In a busy app that tells the keyboard where the cursor is a few keys late, two presses of Delete followed at once by a letter could cut the word in two. The late report of the first Delete showed the cursor where the new letter had just put it, so the keyboard took it for that letter's report. The report of the second Delete then looked like a move of the cursor, and the rest of the word was typed as a new one ("привет. ", Delete twice, "гдк " left "приветгдк " and taught a correction you never made). Now the keyboard tells the two apart by the composing text that only the letter has, takes each Delete's report as its own, and corrects the word as when the app reports in time ("привет где ").

Test:
- In Russian, type "привет. ", press Delete twice (the space and the period go), and type "гдк " at once: "привет где ".
- The same with a tap right where the cursor is after "г".

Watch for:
- A word after Delete left uncorrected, or split in two.
- A tap after Delete that the keyboard ignores: the next word should start where you tapped.
