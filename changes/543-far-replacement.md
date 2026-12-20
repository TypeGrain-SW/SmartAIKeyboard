title: A word several slips from what you typed is offered, not put in
issue: 543
---
A word you type is no longer replaced on its own by a word three or more slips away unless that word is clearly the best reading; otherwise your word stays as typed and the word is offered first above the keyboard. This holds for words the dictionary lacks and for dictionary words the sentence would change. Before, typing a long word the dictionary lacks with a few slips could turn it into a quite different word that you had to undo. Words one or two slips away are put right as before, and so are fixes you have made by hand before.

Test:
- Type `ьаблерлне` in Russian, pressing on the edges of the keys, and press Space: the word stays as typed, with `таблеток` first above the keyboard.
- Type `песпттание` in Russian, pressing the middle of each key, and press Space: it becomes `печатание` (now in the dictionary), never `печатаете`. Pressed on the edges of the keys as above, `печатание` leads too little for its three slips: the word stays as typed, with `печатание` first above the keyboard.
- Type `обычных кдпвиаьур` in Russian and press Space: it becomes `обычных клавиатур`. The same word with one letter more (`клавиатуре`, `клавиатуры`) does not hold it back.
- Type `пожлуйста`, `информацыя` and `достопримечательость` in Russian and `acommodation` in English and press Space: each is put right.

Watch for:
- A long word typed with three slips that used to be put right and now stays as typed.
- A long word the dictionary lacks still replaced by a word four slips away when that word is far ahead of every other reading (`идиокоатия` as `демократия`): the lead it needs grows by a fixed step per slip, and that case leads by more.
