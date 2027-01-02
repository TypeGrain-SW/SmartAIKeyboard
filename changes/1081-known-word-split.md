title: A word of the list is no longer split in two by itself in the new languages
issue: 1081
---
In the languages you download, a right word could be split in two when you typed the next word: the Czech "Toma už" became "Tom a už", and the Serbian "Тому је" could become "То му је". The keyboard took a pair of words its data does not list for one that nobody ever wrote. Now such a word stays as you typed it, and the two words are only offered above the keys.
English, Russian and Hebrew work as before.

Test:
- In Czech, type "Toma už tady není" at the start of a message: "Toma" stays. Right after the space key for "Toma" nothing is changed either.
- In Ukrainian, type "том із Бостона": "із" stays.
- In English, type "howwe is" and in Russian "такты думаешь": they still become "how we is" and "так ты думаешь".

Watch for:
- Two words typed without the space that stay together in a downloaded language more often than before.
