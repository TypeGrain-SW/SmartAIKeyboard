title: First setup offers the typing logs, each with its own consent
issue: 455
events: settings_help_us
---
The first-run step now ends with one card that offers Anonymous typing stats and, as an option, Also send corrected words, with Turn on and Not now.
Turn on asks the same consents as the switches in Help & feedback; nothing is on until you agree, and the corrected words only if you ticked them. Not now turns nothing on.
The card shows once, in every build, the Play build too; the switches in Help & feedback are unchanged.

Test:
- Install fresh (uninstall first), turn the keyboard on and choose it: the step opens; scroll to its end and read the Typing logs card.
- Tap Turn on without ticking the words: the stats' consent shows; tap Turn on there. The card says the logs are on, and Help & feedback shows Anonymous typing stats on and Also send corrected words off.
- Install fresh again, tick Also send corrected words, tap Turn on and agree to both questions: both switches in Help & feedback are on.
- Install fresh again and tap Not now: nothing is on, and the card does not show when you open Help make Typegrain better again.
- Install fresh again and tap Skip without answering: the card does not come back either.
- Do it with the phone in Russian and in Hebrew, and in dark mode.

Watch for:
- Anything turned on before you agreed, or the corrected words on when you did not tick them.
- The card showing a second time, or after an update for someone who already used the keyboard.
- Text cut short in the card in any of the three languages.
