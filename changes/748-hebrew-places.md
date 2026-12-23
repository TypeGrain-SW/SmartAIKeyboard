title: Hebrew town, country and first names are known
issue: 748
---
The Hebrew keyboard now knows the towns of Israel ("חולון", "הרצליה", "לוד", "ערד"), countries and places of the world, and first names and surnames people in Israel use ("אורית", "רונית", "דהן"), also with an attached prefix ("בחולון", "ובחולון"). It no longer corrects them into another word, and a typo in one is put right or offered on the strip. Two-word town names ("ראש העין") are known as pairs. "ראשלצ" is put in as "ראשל״צ"; "פ״ת" and "ב״ש" are offered on the strip. A name that a slip of a very common word types more often than people mean it is not added yet, and words with a geresh ("צ׳יפס") are left for #761.

Test:
- In Hebrew, type `גר בחולון` and press Space: `בחולון` stays.
- Type `גר בכרמיאך` and press Space: `בכרמיאל`.
- Type `אני מלוד` and press Space: `מלוד` stays.
- Type `ראשלצ` and press Space: `ראשל״צ`.

Watch for:
- A town or name put in where an ordinary word was meant ("ליד" typed and changed to "לוד").
- A typo of a common word left as it is because it now spells a place.
