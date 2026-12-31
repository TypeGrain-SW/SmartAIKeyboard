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

## Run

    ./gradlew :app:fitTypist -PsimLogs=<folder>
    ./gradlew :app:simulate -PsimLangs=en,ru,he -PsimProfile=kinds -PsimShapes=all -PsimThreads=3
    ./gradlew :app:simulate -PsimProfile=fitted -PsimTexts=<folder>      # <folder>/<lang>/*.tsv of tools/talk
    ./gradlew :app:simulate -PsimFit=<file>                              # another fit

The folder of texts must be outside the repository. The report about them has counts and single words only.
