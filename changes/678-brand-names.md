title: More brand names are known and get their capitals, and more surnames are offered
issue: 678
---
The keyboard now knows several hundred more brand, app and company names in English and Russian, and writes them as they are written ("shopify" becomes "Shopify", "кинопоиск" becomes "Кинопоиск", "doordash" becomes "DoorDash"). It no longer corrects them to another word. Brand names that are ordinary words as well ("signal", "orange") are not changed. Russian surnames that are also ordinary-looking words are offered with their capital on the strip and are not put in by themselves.

Test:
- In English, type `i paid with venmo` and press Space: `Venmo`.
- Type `she ordered on doordash` and press Space: `DoorDash`.
- In Russian, type `купил на авито` and press Space: `Авито`.
- Type `смотрю кинопоиск` and press Space: `Кинопоиск`.
- In English, type `send a signal` and press Space: `signal` stays.

Watch for:
- An ordinary word put in with a capital in the middle of a sentence.
- A brand corrected into another word, or a typo corrected into a brand name.
