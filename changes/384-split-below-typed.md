title: A long word you typed right is not split before a short word at its end
issue: 384
---
A word the dictionary does not know is never split into two words when the split scores below the word as you typed it, whatever the autocorrect setting. When one of the two words would have only two letters, the split must also beat your word clearly, unless the two words often go together. A missed space after a word of one letter, such as `в` or `a`, is put back as before. This keeps long word forms the dictionary lacks, such as a name with a case ending, as you typed them, in every language. The split is still offered above the keyboard.

Test:
- At the start of a message, type `strangersem` in English and `призракон` in Russian. Press Space after each and check that the word stays as typed, with `strangers em` and `призрак он` offered above the keyboard.
- Type `ofthe` in English, `незнал` in Russian and `לאיודע` in Hebrew. Press Space after each and check for `of the`, `не знал` and `לא יודע`.
