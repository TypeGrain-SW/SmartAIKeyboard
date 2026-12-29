title: More glued words are split when a key was also missed
issue: 414
---
Words typed without the space are now also read with a wrong key in each of the two words, a letter hit instead of the space, a key far from the right one, or two spaces missed ("чтотыпредлагаешь").
The common word pairs are read this way. Where it is not clear enough, the words are offered on the strip instead.

Test:
- At the start of a message type "хотабы" and Space: "Хотя бы" goes in.
- Type "чтотыпредлагаешь" and Space: "что ты предлагаешь". Type "вскде": "все же" is on the strip.
- Type "thanksforthe" and Space: "thanks for the".

Watch for:
- A long name or a rare word that is split into two or three words.