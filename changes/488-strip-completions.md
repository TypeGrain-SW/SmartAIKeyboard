title: Finishing a word from the strip no longer teaches a typo fix
issue: 488
events: pick, cursor_pick
---
Tapping a suggestion that only finishes the word you typed (`толь` to `только`) counts as using that word, so the strip offers it sooner. It is no longer learned as a typo fix, so typing the start of the word and Space keeps what you typed.
A suggestion that corrects your word (`превет` to `привет`) is learned as before. Finished words learned as fixes before are dropped when the keyboard loads; your words are kept.

Test:
- In Russian, type `и сво`, tap `свой` in the strip and send. Repeat 3 times. Type `и сво` and Space: check that it stays `сво`, and that `свой` is still offered.
- Type `превет`, tap `привет` in the strip and send twice. Check that `превет` and Space still becomes `привет`.

Watch for:
- A word you often finish from the strip that is offered later than before.
