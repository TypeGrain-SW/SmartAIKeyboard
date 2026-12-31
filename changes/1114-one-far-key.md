title: A long word with one wrong key far away is corrected
issue: 1114
---
When one letter of a long word is hit far from its key, the right word now goes in by itself if no other word is as near:
"дкзайну" becomes "дизайну", "tezcher" becomes "teacher". Before, it was only offered.

Test:
- In Russian, type "дкзайну" and a space: it becomes "дизайну".
- In English, type "our tezcher" and a space: it becomes "our teacher".
- In Russian, at the start of a sentence, type "отэуда" and a space: it stays, "откуда" is offered.

Watch for:
- A rare long word or a name, typed right, that is changed into another word.
