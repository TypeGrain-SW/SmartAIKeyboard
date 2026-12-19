# #495 experiment: re-checking earlier words with the words after them (mode A)

Phase 1 was an offline prototype on branch `exp/495-message-recheck`; its eval ran only with `app/build/recheck495` present. Phase 2 ships the one-word-late check in the app (see "Phase 2 in the app" at the end). Its eval, `app/src/test/java/com/github/dm17ryk/smartaikeyboard/engine/MessageRecheckEvalTest.kt`, now runs with every unit-test run, measures the shipped `Corrector.recheckBack` and writes `app/build/recheck495-report.txt`.

## Question

Does judging the earlier words of a message again, with the words after them, fix more words than it breaks?
**Mode A** uses only the shipping word-pair data: P(word | previous) and P(next | word).
**Mode B** (with the #489 neural model) was not run: the model is not on master. It lives on the unmerged `feat/neural-lm-app` branch. That branch already has its own sentence-end re-check offer from the model (`NeuralSuggestions.recheck`, margin 5). The #564 underline for that offer is on the local `feat/564-recheck-underline` branch, which is based on `feat/neural-lm-app`.

## Method

- **Messages:** the held-out sentences `eval/sentences_{en,ru,he}.txt` (3000 per language, not counted into the word pairs), the same sets `ContextEvalTest` uses. Each sentence is typed as one message, word by word. One word per sentence gets an in-word typo (`Typos.IN_WORD_WEIGHTS`), as in `ContextEvalTest` and the neural re-check eval.
- **First pass:** the keyboard as it is. `Corrector.correct(typed, word before)` decides each word.
- **Journal:** one entry per word: what was typed, the corrector's readings of it with their scores (the typed word, up to 6 corrections and completions within 12 of the committed word), what the first pass chose, and whether the user locked it.
- **Re-check:** runs after every word and once more at the sentence end. Every earlier word that has a word after it is scored again. A reading `a` gets the corrector's score of `a` after the word that now stands before it, plus `log P(next | a)`. The word changes to its best reading only when that reading wins:
  - **LEAD rule:** the total beats the current word by the margin, and the right context (`X = log P(next | a) - log P(next | current)`) is in favour of the change (`X > 0`).
  - **EVIDENCE rule:** the total leads at all, and `X` alone reaches the margin. The neural re-check uses this rule.
- **Words the re-check never changes:** a word the simulated user undid or picked, and the pieces of a token glued with no space ("can" and "t" of "can't"). The keyboard never judges such pieces as words of their own.
- **Split:** the even sentences (dev) choose the rule and the margin. The objective is fixed - 2 x broken, summed over the three languages. The odd sentences (test, held out) give every figure below.

## Results (test half, rule LEAD)

Margin 8 was chosen on dev (LEAD beats EVIDENCE at every margin).

| lang | words | typos | fixed | broken | net | first pass right -> after | earlier-word changes / 1000 words | messages with a change |
|---|---|---|---|---|---|---|---|---|
| en | 11100 | 1460 | 54 | 2 | +52 | 96.83% -> 97.30% | 5.5 | 4.1% |
| ru | 8519 | 1465 | 29 | 9 | +20 | 97.93% -> 98.17% | 4.7 | 2.7% |
| he | 7784 | 1445 | 81 | 10 | +71 | 91.86% -> 92.77% | 12.5 | 6.5% |

A stricter margin, 12, is the dev choice when a broken word weighs 10 fixed ones (see the break-even below). On the test half it gives: en +24 / -1, ru +16 / -2, he +29 / -1.

Full test sweep for information (fixed / broken, not used for the choice):

| margin | 0 | 2 | 4 | 6 | 8 | 10 | 12 | 15 |
|---|---|---|---|---|---|---|---|---|
| en | 102/97 | 92/43 | 81/18 | 64/6 | 54/2 | 37/1 | 24/1 | 8/0 |
| ru | 42/118 | 39/53 | 34/27 | 30/15 | 29/9 | 23/6 | 16/2 | 11/0 |
| he | 188/207 | 175/106 | 159/49 | 118/21 | 81/10 | 57/4 | 29/1 | 13/0 |

- **What gets fixed:** almost only typos the first pass left as typed (en 52 of 54, ru 26 of 29, he 79 of 81). These are mostly short words the corrector refuses to change on the left context alone: th -> the, wss -> was, мнн -> мне, эоо -> это, הי -> היא. A few are real-word typos (passenger -> passengers, это -> этом). Only 2-3 per language take back the first pass's own wrong correction (новой -> носовой).
- **What breaks:** right words changed to another form that the next word prefers: debt -> debts, был -> было, избегать -> избежать, חייב -> חייבת, המועמדים -> מהמועמדים. No right correction of the first pass was undone.
- **Reach:** every change was to the word just before the newest one (reach 1: en 61, ru 40, he 97). Nothing reached 2 or more words back, and the sentence-end pass changed nothing. Word pairs see only the next word, so mode A is in effect a **one-word-late check**: judge word i once word i+1 is finished. The whole-message search adds nothing here. It needs a model that sees farther (#489).
- **User locks:** with a simulated user who undoes half of the wrong corrections and picks the meant word from the top 3 for 30% of the missed typos, the net stays positive: en +36, ru +11, he +49. No locked word is changed.
- **Rare words:** valid rare words the dictionary lacks (`eval/heldout_*`), typed exactly, one per message. The first pass changes 12.9 / 12.7 / 13.7% of them (en / ru / he), and the share is the same after the re-check.

## Break-even typo rate

The eval puts one typo in every sentence: 13% (en), 17% (ru) and 19% (he) of the words. That is far more than in real typing. Fixes grow with the number of typos, while breaks grow with the number of right words. So the share of typed words with a typo at which fixed = broken is broken rate / (fix rate + broken rate):

| lang | margin 8: fix rate per typo / break rate per right word -> break-even | margin 12 -> break-even |
|---|---|---|
| en | 3.7% / 0.021% -> 0.6% | 1.6% / 0.010% -> 0.6% |
| ru | 2.0% / 0.13% -> 6.0% | 1.1% / 0.028% -> 2.5% |
| he | 5.6% / 0.16% -> 2.7% | 2.0% / 0.016% -> 0.8% |

At margin 8, Russian helps only when more than about 6% of the typed words have a typo, and Hebrew only above about 3%. Margin 12 brings ru to 2.5% and he to 0.8%, at about half the fixes.

## Recommendation

- **Mode A is worth a phase 2 as a narrow feature:** a one-word-late check, not a whole-message re-decode.
  - Auto-change only at **margin 12** with the LEAD rule.
  - Below that, at **margin 8**, offer the fix on the strip (the `↺` offer with the #564 underline) and do not apply it. A wrong offer that is ignored costs nothing.
  - Measure the real typo rate from the logs (by script only) before choosing 8 for auto-change.
- **The whole-message idea itself waits for #489.** With word pairs only, no change ever reached past the next word.

## What phase 2 (in app) needs

- **A per-message journal** in `AutocorrectSession`: per word, the typed text, its range, the `Corrector.Result` readings with scores, what was committed, and a lock flag. Set the lock on undo, a strip pick, typing over the word, or a cursor edit. Drop the journal on a field change, a send, or a cursor jump.
- **A corrector call** that scores a reading after word A and before word B (`log P(next | a)` plus the existing left-context score). `splitBack` already does the same arithmetic. The re-check runs when the word after is finished, on the same timing as the accidental-space join and `splitBack`.
- **The change itself:** replace only the word before the one just finished, and never a glued piece ("can't", "кто-то"), a locked word, or text that was sent. The word flashes. One Backspace or a tap restores it, and that restore counts as an undo for learning. The #564 underline marks a pending offer.
- **Tests:** this eval as a regression guard with bounds like the other evals (broken <= a few per 1000 words, rare-word harm unchanged). Add session tests for the lock rules and the restore.
- **Side finding to look at separately:** typed "ahere" at a sentence start is committed as "a-here" by the first pass. The re-check then fixed it to "where".

## Phase 2 in the app

Dmitry's decision (2026-12-19): change at margin 12, offer from margin 8, only the word just before the newest one.

- **Engine:** `Corrector.recheckBack` scores the readings of a finished word (its stored `Corrector.Result`: the typed word, up to 6 corrections and completions within 12 of the committed word) after the word before it, plus `log P(next | reading)`, with the LEAD rule. Margins are `Config.recheckMargin` (12) and `Config.recheckOfferMargin` (8). It runs once per Space or sentence end, never per key, with no second `correct()` call.
- **Session:** `AutocorrectSession.finishWord` runs it right after the #190 split, on the same text check (the word, one space, the new word, its trailing). A change replaces the earlier word and is journaled as its correction (`replaces=1`). Backspace puts back the earlier word as typed (with the period or other mark that ended the new word, when that made the change), or only the new word when that word was corrected too. The toolbar's Undo puts back both. `FinalEditLearner.onUndone` now takes back as many journal entries as the restored words fill and rejects each corrected one (`learn_undo`, `rejectedHere`).
- **Offer:** a lead between 8 and 12, any lead with autocorrect off, or any lead for an acronym or a capitalized word mid-sentence ("TH", "Th", kept as the first pass keeps names), changes nothing. The strip's middle slot shows `earlier → fix` until the next key, cursor move or pick. A tap is journaled as a pick of the earlier word.
- **Never touched:** a word picked from the strip or undone (both leave the session's word list), a word typed back (picked up again by the cursor or Backspace), a piece of a token glued to the word before it ("x-th", "didn't") or an identifier word, a word checked late (#285), and a change rejected in this field (logged with `how` `rejected`). No correction runs in private fields; in incognito the change is made and undone as any correction, but nothing is learned or logged.
- **Debug log:** one event, `recheck`, with `typed` and `committed` (word fields, starred like the `word` event's), `next`, `context`, `lead`, `evidence`, `of` (the earlier word's number), `len`, `made`, `how` (`auto`, `offer`, `tap`, `rejected`) and `n` when made. The relay keeps the words only when `made` is true, as for `split_back`.

Eval with the shipped code (`MessageRecheckEvalTest`, odd sentences, one check per new word):

| lang | words | typos | fixed | broken | net | changes / 1000 words | offers (right / wrong) | first pass right -> after |
|---|---|---|---|---|---|---|---|---|
| en | 11100 | 1460 | 23 | 1 | +22 | 2.43 | 32 (29 / 1) | 96.84% -> 97.04% |
| ru | 8519 | 1465 | 16 | 2 | +14 | 2.11 | 22 (13 / 7) | 97.93% -> 98.10% |
| he | 7784 | 1445 | 29 | 1 | +28 | 4.11 | 65 (52 / 9) | 91.86% -> 92.21% |

With the simulated user's undo and pick: en +17, ru +9, he +23. Rare words typed right are changed exactly as often as by the first pass (12.9 / 12.7 / 13.7%). The test fails if a language breaks more than 1 word per 1000, fixes no more than it breaks, or harms more rare words than the first pass.
