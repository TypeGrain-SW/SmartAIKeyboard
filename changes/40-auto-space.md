title: Automatic space after a comma, a period and a picked suggestion: a switch for each
issue: 40
events: settings_typing
---
Settings > Typing > Automatic space has three switches: after a comma (with ; ! and ?), after a period, after a picked suggestion.
They start as the keyboard always typed: comma and suggestion on, period off. In every language.

Test:
- Turn off After a comma, ! and ?: type "yes,no" and "ok!go": both stay glued. Turn it on again: "yes, no".
- Turn on After a period: type "Yes.no": it becomes "Yes. no", and Shift comes on right after the period. "3.5" stays "3.5".
- Do the same in Russian and Hebrew.
- Turn off After a picked suggestion: type "hel" and tap "hello": no space after it; type a comma, then a letter: "hello, w".

Watch for:
- A space added in a password, e-mail or link field.
- A word put back as typed, or changed, when a letter follows a period that gets its space.
