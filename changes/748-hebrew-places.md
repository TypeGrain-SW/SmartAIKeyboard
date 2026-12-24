title: Hebrew town, country and first names are known
issue: 748
---
The Hebrew keyboard now knows the towns of Israel ("חולון", "הרצליה", "לוד", "ערד"), countries and places of the world with a name of one word ("שומרון" too), and first names and surnames people in Israel use ("אורית", "רונית", "דהן"), also with an attached prefix ("בחולון", "ובחולון"). It no longer corrects them into another word, and a typo in one is put right or offered on the strip. Two-word town names ("ראש העין", "הוד השרון") are known as pairs. "ראשלצ" is put in as "ראשל״צ"; "פ״ת" and "ב״ש" are offered on the strip. A place or name one slip away from one of the 10,000 most common words (a near key, a letter left out, doubled or swapped; outside Israel also one letter more than one of the 1,000 most common words) is not added, unless it is a country, a town of Israel of 20,000 people or more or on the hand lists; words with a geresh ("צ׳יפס") are left for #761.

Test:
- In Hebrew, type `גר בחולון` and press Space: `בחולון` stays.
- Type `גר בכרמיאך` and press Space: `בכרמיאל`.
- Type `אני מלוד` and press Space: `מלוד` stays.
- Type `ראשלצ` and press Space: `ראשל״צ`.

Watch for:
- A town or name put in where an ordinary word was meant ("ליד" typed and changed to "לוד").
- A typo of a common word left as it is because it now spells a place.
