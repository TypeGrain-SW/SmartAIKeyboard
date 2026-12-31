title: A wrong key for the Hebrew prefix before an English word is mended
issue: 1168
---
In a Hebrew message a one-letter prefix often stands before an English word: "ה-update". With the key beside it hit,
"נ-update", nothing was mended. Now the prefix whose key is clearly nearest to the touch goes in when the English word
is finished, also with a tap on the strip; when two are about equally near, the likelier one is offered there. One
Backspace, once the change could be seen, takes it back, and it is not made again before that word in this field.

Test:
- In Hebrew, type "זה נ-", with נ hit at its edge beside ה, switch to English, type "update" and a space: "זה ה-update".
- Wait a second and press Backspace: "זה נ-update". Type the same again in this field: it stays.
- The same, but type "upd" and tap "update" on the strip: "זה ה-update".
- The same with נ hit in its middle: the text stays, and the strip offers another prefix.
- Start a line with "ג-", switch to English, type "update" and a space: it stays.

Watch for:
- A letter before a hyphen and an English word that was meant and is changed.