title: A short typo is fixed once the next word shows what was meant
issue: 495
events: recheck
---
When the next word is finished, the keyboard reads the word before it again, using the words on both sides. If the next word makes another word far more likely, the earlier word is changed: `of th violin` becomes `of the violin`. Backspace or the toolbar's Undo right after it puts back what was typed. If the change is likely but not certain, the text stays and the strip offers it: tap it to change the earlier word. A word you undid, picked from the strip or typed again is never changed or offered.

Test:
- In English, type `of th violin` and press Space. Check that it becomes `of the violin`, and that Backspace puts back `th violin`.
- In English, type `in th morning` and press Space. Check that the text stays, the strip shows `th → the`, and a tap makes it `in the morning`.
- In Russian, type `мнн надо` and press Space. Check that it becomes `мне надо`.
- In Hebrew, type `הי ניסתה` and press Space. Check that the strip offers `הי → היא`.
- Type `of th violin`, press Space, then Backspace and Space. Type `of th violin` again. Check that it stays as typed in this field.

Watch for:
- A word typed right that is changed to another form, such as `his debt amounted` becoming `his debts amounted`.
- An offer on the strip that stays after you start a new word.
