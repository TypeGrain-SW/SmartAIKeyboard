title: Never suggest: words the keyboard never offers, puts in or learns, in every language
issue: 45
events: settings_never_suggest
---
Settings > Dictionary & learning > Never suggest keeps a list of words the keyboard never shows in the suggestions, never autocorrects or completes to, and never learns.
A word typed in full stays as typed. Matching is per word and in any case ("Блин" = "блин", "ёлки" = "елки"); punctuation around a word is dropped ("damn!" is saved as "damn"). The list holds up to 2000 words, goes into the backup file, and Forget everything learned leaves it.
In Learned words, tap a word > Never suggest puts it on the list (Suggest again takes it off).

Test:
- Add "hello" on the Never suggest page. Type "hrllo" and a space: it stays "hrllo", and "hello" is not in the suggestions.
- Type "hello" in full and a space: it stays "hello".
- Add "Блин" and type "блин" and "БЛИН": neither is corrected away, neither is offered for "блмн".
- Add a Hebrew word and check the same.
- In Learned words, tap a word > Never suggest: the row says "never suggested" and the word is on the Never suggest page.
- Save a backup, remove a word, restore: the word is back on the list.

Watch for:
- A blocked word still in the suggestions after a phrase or a two-word suggestion.
- A blocked word typed in full being changed to something else.
- A blocked word in a Debug log (it should show as stars), also while it is typed: while the list has words, every letter key is logged as "*", and starts of a blocked word ("dam") are stars too, as are the words offered, picked or put in for it.
