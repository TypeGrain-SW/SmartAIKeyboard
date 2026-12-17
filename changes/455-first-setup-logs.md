title: First setup offers the typing logs, each with its own consent
issue: 455
events: settings_help_us, settings_logs_step
---
Right after "Help make Typegrain better", first run shows one short step of its own: Anonymous typing stats and, as an option, Also send corrected words, with Turn on and Not now.
Turn on asks the same consents as the switches in Help & feedback; nothing is on until you agree, and the corrected words only if you ticked them. Not now, or Back, turns nothing on.
The step shows once, only during first run, in every build, the Play build too; the switches in Help & feedback are unchanged.

Test:
- Install fresh (uninstall first), turn the keyboard on and choose it: the help step opens. Tap Skip or Done: the Typing logs step follows, alone on its screen.
- Tap Turn on without ticking the words: the stats' consent shows; tap Turn on there. The step closes with a short note, and Help & feedback shows Anonymous typing stats on and Also send corrected words off.
- Install fresh again, tick Also send corrected words, tap Turn on and agree to both questions: both switches in Help & feedback are on.
- Install fresh again and tap Not now: nothing is on, and the step does not come back, also not from Help & feedback.
- Install fresh again, press Home on the help step and open Typegrain again: the Typing logs step opens by itself, once.
- Turn the phone while the step is open with the box ticked: the tick stays.
- Do it with the phone in Russian and in Hebrew, and in dark mode.

Watch for:
- Anything turned on before you agreed, or the corrected words on when you did not tick them.
- The step showing a second time, from Help & feedback, or after an update for someone who already used the keyboard.
- Two consent dialogs after a quick double tap on Turn on.
- Text cut short in the step in any of the three languages.
