title: An age question comes before the switches that send crash reports and typing logs
issue: 451
events: settings_help, settings_logs_step
---
Send crash reports automatically, Anonymous typing stats, Also send corrected words and Debug mode can be turned on only by someone who says they are 16 or older. No birth date: one question, "I am 16 or older" or "I am younger".
Until it is answered the switches are disabled, with a note and Answer above them in Help & feedback. "Younger" keeps them off and turns off any that were on; Change my answer is in the same place. The answer stays on the phone and is never sent.
Switches already on before this update stay on until you answer: Help & feedback asks once when it opens.

Test:
- On a fresh install, open Help & feedback: the switches under Crash reports and Typing logs are greyed out, with a note and Answer above them.
- Tap Answer, then I am 16 or older: the switches can be turned on, and each still asks its own consent.
- Tap Change my answer, then I am younger: every switch turns off and greys out.
- With Anonymous typing stats on from an older build, update and open Help & feedback: the age question shows by itself; I am younger turns the stats off.
- On the first-run Typing logs step, tap Turn on before answering: the age question comes first.
- Do it with the phone in Russian and in Hebrew, and in dark mode.

Watch for:
- A switch that can be turned on before the answer, or that stays on after I am younger.
- The age question showing again after it was answered.
- Two dialogs on top of each other when Help & feedback opens.
