title: Two Hebrew misspelling fixes no longer change the wrong word
issue: 1010
---
"בלוקך" and "שלוקך" stay as typed; they became "בלוקח" and "שלוקח".
"נוהבת" becomes "נוהגת" again, not "אוהבת". "לוקך" is no longer changed by itself: "לוקח" is offered first.

Test:
- Type "בלוקך" in Hebrew and a space: it stays.
- Type "נוהבת": it becomes "נוהגת". Type "עוהבת": it becomes "אוהבת".
- Type "לוקך": it stays, and "לוקח" is the first suggestion.

Watch for:
- A right Hebrew word with a prefix and an ending that is changed.
