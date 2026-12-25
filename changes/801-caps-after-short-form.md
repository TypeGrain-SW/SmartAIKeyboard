title: No automatic capital after short forms like "тыс." and "approx."
issue: 801
---
After a few short forms that a lower-case word follows far more often than a capital one, Shift no longer turns on by itself for the next word: "5 тыс. рублей", "напр. так", "approx. 5 km" stay in lower case. In Russian they are тыс., млн., млрд., напр., общ., зам., экон., геогр., физ., спец., отд., рус., сб., обл., греч. and акад.; in English dept., avg., Blvd., inc. and approx. The choice is by counting what follows each form in Wikipedia, Tatoeba and books. After every other short form Shift still turns on, as after any period, because a capital follows it more often: "др." (1224 capitals, 414 lower case, and 1,576 line ends), "и пр.", "etc.", "Mrs.", "Св.", "ул.", "проф.", "кг." and the names and titles. Hebrew has no capitals and does not change. The Translate panel's own Shift follows the same list, and a new line there starts a sentence after any form. Two quick spaces, which end the sentence by your own gesture, turn Shift on after any form. The text check knows the same forms, so it no longer underlines the lower-case word after "напр." or "avg." as a missing capital. The lists mark these forms with " ~"; an older version of the keyboard skips the mark.

Test:
- In Russian type "их было 5 тыс. ": Shift stays off. Type "яблоки, груши и др. ": Shift turns on. Type "мы ушли до. ": Shift turns on.
- In English type "it costs approx. ": Shift stays off. Type "Dear Mrs. ": Shift turns on. Type "We went home. ": Shift turns on.
- Type "5 тыс" and two quick spaces: "5 тыс. " and Shift turns on.
- Run the text check on "напр. так" and "main Blvd. street": no missing capital is shown.
- Move the cursor back to just after "5 тыс. " in a longer text: Shift stays off there.

Watch for:
- Shift that turns on after "тыс. " or "approx. ".
- Shift that stays off after "др. ", "etc. " or an ordinary word and its period.
