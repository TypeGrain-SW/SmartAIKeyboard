title: Debug mode's log keeps no e-mail addresses and no digits
issue: 662
---
Debug mode's log now writes e-mail addresses as stars, one per character, and every digit as a star (phone numbers, PINs, codes, card numbers, years, dates, times, prices), so only the length stays. It also covers an address typed in an ordinary text field, such as a shop's sign-in page, where the field type does not mark it. Digit keys, and the keys typed in an address, are written as stars in the key events too. It looks for addresses and numbers; it does not promise that none is left (the part before the @ stays readable in the single keys typed before it).

Test:
- Turn Debug mode on. In a chat, type "write to anna.k@example.com or call +1 415 555 0132" and close the keyboard. In Share logs, the text event has stars where the address and the number were; the rest of the sentence is readable.
- Type the same address one key at a time: the keys before the @ are logged as before, the ones after it show * with their class. Digit keys show * always.
- Type "meet @ 5pm, 3.5 and 1,000": every digit is a star, the rest is readable. The app name in the text event and the phone and version in the first line of a file keep their digits.

Watch for:
- A digit left in a typed text, or typing after an address still hidden, also after a Space and a Backspace, or with the cursor put into an address.
- A chat with @name mentions, also "(@name)" and quoted ones, turning to stars: only a token with a letter, a digit, a mark or a star before its @ is an address; a word that begins with @ stays readable.
- Letters typed into an address after Backspaces, cursor keys or a paste staying readable in the key events.
