title: A glued pair with a wrong key becomes the usual words, not a rare pair
issue: 756
---
"Тыде" at the start of a message is now "Ты же" ("д" is next to "ж"). Before, it was split into two words that hardly ever stand together ("Ты де").
Two glued words with two errors no longer become a rare word: "какионп" stays as you typed it, with "как она" first on the strip.

Test:
- At the start of a message type "тыде" and Space: "Ты же" goes in.
- Type "какионп" and Space: it stays, and "как она" is on the strip.
- In English type "whatus" and Space: "what is".

Watch for:
- Two words you typed right but for the space that become another pair.
