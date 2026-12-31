# Simulated typists

For the typing tester (#1132, steps 2 and 4). The code is in `app/src/test/java/.../sim`.

## Who types

`fitted` is measured: 59,589 letter presses of one person, statistics only (`typist_fitted.json`). The others are that typist
with a few numbers changed (`TypistKind`). Each number is against the fitted one.

| Typist | Spread of the touch | Time between presses | Other slips | Fingers | From where |
|---|---|---|---|---|---|
| `fitted` | 1 | 1 | 1 | 1 | the logs |
| `exact` | 0.75 | 0.95 | 0.5 | 2 | time: two thumbs, 38 words a minute [1]; the rest is a guess |
| `careless` | 1.2 | 0.72 | 1.5 | 2 | time: two thumbs, 50 words a minute; slips: wrong in 11 % against 7 to 8 % with one finger [2]; spread is a guess |
| `older` | 1.4 | 3 | 3 | 1 | slower and with more slips [3], but milder than those beginners; all three numbers are guesses |
| `onefinger` | 1 | 1.4 | 1 | 1 | time: one index finger, 26 words a minute [1] |
| `tablet` | 1.5 | 1 | 1 | 2 | a guess, as in `TabletKeysEvalTest` |

1. Palin et al., How do people type on mobile devices?, MobileHCI 2019. The mean of all was 36.2 words a minute, about the pace of the fitted typist.
2. Azenkot and Zhai, Touch behavior with different postures on soft smartphone keyboards, MobileHCI 2012.
3. Nicolau and Jorge, Elderly text-entry performance on touchscreens, ASSETS 2012: 15 older people, 4.7 words a minute on a phone.

The figures by posture and those of 2 and 3 were read in summaries and later papers that quote them, not in the papers themselves.

## On what

`SimShape`: `phone`, `phone-sideways`, `tablet`, `tablet-sideways`. A finger scatters as far in dp on each as on the phone.
That was measured on a phone held upright only.

## Slips with the space bar

The fit counts them by place, never by letter (`SpacePlaces`): which key came for a space ("left1:bottom" is one key width left
of the bar's middle, in the lowest row), after which row a space is missed, and after which row there is one too many.
A fit made before this has no such places; the typist then does as before.

## The older fit

`typist_fitted_2026-12-11.json` is the first fit, from 4,181 presses. `MixedMessagesEvalTest` types with it, because its numbers (`TODAY`)
were made with it: numbers compare only with numbers from the same input. The newer fit has numbers of its own there (`TODAY_NEWER_FIT`).
`WordsByPlaceEvalTest` types with the older fit too: its limits were set with it.

## Wrong keys: the typist makes more than the logs count

In Russian the typist hits a wrong key 6.9 times in 100 letters; the logs count 3.2. `FitLoopEvalTest` lets the typist type, writes that down as a
log and fits it again:

- The touch comes back as it was (spread 0.244 against 0.242), so the spread is not counted twice. The typist never uses the
  logged rate of wrong keys either: they come from the touch alone.
- The fit counts slips by word, not by letter, and a word with two slips or more is not counted as wrong keys. So it counts 4.6 of the 6.9 when every
  wrong word is mended in the end, and 4.3 when only the keyboard mends.
- That leaves 3.2 against 4.3 or more. This part is an error of the model: to the right it hits 1.6 times as many wrong keys as
  the logs count, to the left no more than they do. The real touch seems to have a shorter tail to the right than the bell curve that is fitted.

To mend it the fit needs two more statistics from the logs: how often a touch lands in each twentieth of a key's width, by row, and the same for the
presses that turned out to be wrong keys. A factor chosen without them would be a guess, so there is none.

## Run

    ./gradlew :app:fitTypist -PsimLogs=<folder>
    ./gradlew :app:simulate -PsimLangs=en,ru,he -PsimProfile=kinds -PsimShapes=all -PsimThreads=3
    ./gradlew :app:simulate -PsimProfile=fitted -PsimTexts=<folder>      # <folder>/<lang>/*.tsv of tools/talk
    ./gradlew :app:simulate -PsimFit=<file>                              # another fit

Two measurements run only when asked, with a number of seeds in the environment: `FIT_LOOP=1` (`FitLoopEvalTest`) and `MIXED_SLIPS=6`
(`MixedSlipsEvalTest`: English words in mixed messages by kind of slip, and the same presses elsewhere).

The folder of texts must be outside the repository. The report about them has counts and single words only.
