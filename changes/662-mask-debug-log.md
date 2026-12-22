title: Debug mode's log keeps no e-mail addresses, phone numbers or card numbers
issue: 662
---
Debug mode's log now writes e-mail addresses, phone numbers and every run of four or more digits (a PIN, a code, a card number; not a year, a date or a time) as stars, one per character, so only the length stays. It also covers an address typed in an ordinary text field, such as a shop's sign-in page, where the field type does not mark it. Digit keys, and the keys typed after an @, are written as stars in the key events too.

Test:
- Turn Debug mode on. In a chat, type "write to anna.k@example.com or call +1 415 555 0132" and close the keyboard. In Share logs, the text event has stars where the address and the number were; the rest of the sentence is readable.
- Type the same address one key at a time: the keys before the @ are logged as before, the ones after it show * with their class. Digit keys show * always.
- Type "meet @ 5pm, 3.5 and 1,000": nothing is hidden.

Watch for:
- A date, a time or a price turned into stars, or typing after an address still hidden.
