title: Fast typing on a busy phone keeps its corrections and capitals
issue: 763
events: word_moved
---
When the phone was busy and you typed quickly, the word you were typing could fall apart letter by letter. Space then left typos and small letters as typed («превет», «краснодвр», «в кабуле»), and such a typo could even be learned as a word. The app's news about the cursor came a key or more late, and the keyboard took it for a tap elsewhere. Now it tells its own late news from a real tap. When unsure, it checks the field before the next key types on, so a tap still ends the word and the next letter, Delete or suggestion goes where you tapped. A typo the keyboard leaves behind after such a check is not learned as a word. Words you fix or leave by tapping teach as before.

Test:
- Type quickly in a chat app, ideally while the phone is busy (an app loading, a call), words with typos and names: «превет», «спосибо», «он в кабуле». Each one is corrected or capitalised on Space, as when typing slowly.
- While typing a word, tap elsewhere in the text and type a letter or press Delete at once: it acts where you tapped, and the word you left stays as it was.
- Tap right in front of the word you are typing, then type a letter: it goes in front of the word, never at its end.
- Type a typo, tap into it, fix the letter and send: the fixed word is learned as before.

Watch for:
- A letter that lands at the old place after a tap, or a word that appears twice.
- A typo among your learned words that you never kept on purpose.
- `word_moved` events in the log when you did not tap anywhere.
