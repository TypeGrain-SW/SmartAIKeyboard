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

## Wrong keys

The logs show 2,617 wrong keys beside the right one in 59,589 letters: 1,757 in words with one slip and 860 in words with more (75 such words
could not be read). That is 4.4 in 100 letters. By the shape of the touch, 72 % of all wrong keys were put right, so about 6.1 were made. The
typist makes 5.8 in Russian. The rate of 3.2 used before left out the words with several slips and the wrong keys nobody mended.
The space bar was hit for a letter of the lowest row about 2 times in 1,000 letters, reckoned from the logs; the typist does it 3 times.

## The measured shape of the touch

The fit takes the shape of the touch from the logs instead of a bell curve (`TouchShape`). A fit without one types as before, press for press.
The layouts it fits with have the keys as the phone draws them, Shift and Delete as wide as a letter (`SimTools.phoneLayouts`). The engine, and the keyboard the
typist types on with it, still has these two 1.5 keys wide (#1026).

What is counted, in cells a twentieth of a key wide, never fewer than 5 presses in one (`TouchCounts`, `landed` in the file):

- where on the key hit the presses land, by row, across and along;
- where wrong keys land, seen from the key meant, by row and by the side the wrong key is on. Only keys beside the right one count.
  Words with two slips or more are read too, letter by letter, unless more than half of the word changed; the file says how many words were not read.

A key logs its own touches and the misses of its neighbours alike. `TouchUnfold` takes them apart: it looks for the smooth shape, the share of wrong
keys that was put right, and the share that was no miss but another letter meant, which together make these counts the likeliest.
The logs have two decimals, so a miss by a hair is logged on the very edge of the wrong key: it counts on the key it hit.
Up and down, the share put right is taken from the one across. Below the lowest row is the space bar, which logs no place: there the shape is held to how
often the bar was hit for a letter inside a word. Above the top row there is no key at all; what goes there is only the shape going on. The typist then keeps the rank of each touch among the bell curves (so keys and moves
keep their effect) and takes its place from the shape.

Does the typist land as its owner does? Russian, two seeds, beyond the left and the right edge of the key aimed at:

| Row | Older fit, bell curve | This fit | The shape in the file | Its keys' own counts against the owner's, most off: older > this |
|---|---|---|---|---|
| top | 1.5 %, 4.4 % | 1.6 %, 3.5 % | 1.8 %, 3.4 % | 2.6 > 0.8 points |
| middle | 1.1 %, 5.8 % | 1.3 %, 4.7 % | 1.3 %, 4.8 % | 1.5 > 0.9 points |
| bottom | 0.1 %, 7.8 % | 0.3 %, 6.0 % | 0.3 %, 5.9 % | 3.2 > 0.4 points |

## What goes into the repository

`PublicFit` cleans a fit before it is written: no dates, and counts in fives (under 5 is written as 0 or left out). Rates, and the chances of a
lost press, are worked out again from the counts as written.
The "fewer than five" rule keeps the published file tidy and free of one-off events. It is not an anonymity guarantee: a count of 1 to 4 can
sometimes be worked out from the other numbers. The file holds no text, no words and no order of letters, so that tells nothing about what was written.
A rate seen 1 to 4 times has no `count` and is the same for 1 as for 4 (2.5 / `of`); a chance under 0.01 is written with four digits, so it does not
come out as none. Thin places and times are joined with their neighbours first. The cells of the touch shape add up to 100,000, whatever the number
of presses. A fit from few logs can be written too.
A row of keys with fewer than 100 spaces (or letters) has no rate of its own and takes the rate of all: below 100 a single slip is more than 1 %,
more than the whole rate (0.7 % of the spaces are missed). When a row would still come to a chance of 1, no row has a rate of its own.
The cells of the wrong keys add up to the number of wrong keys with their touch, which is never more than all wrong keys.
One kept fit, `typist_fitted_2026-12-31.json` (two gates type with it), has its counts in fives and its rates as they were, with one exception:
`space.places.letterForSpace` is still as counted, because the typist draws letters by these numbers and the gates' results would change.
The estimates worked out of the presses (offsets, times, the touch shape, `caught`, `otherwise`) are written as fitted.
The short report (`-PsimFitReport`) is not cleaned, is written in any case, and stays outside.

## The check with known shapes
`FitLoopEvalTest` types with a known shape on the keys as the phone draws them, logs it with the phone's rounding, fits that with the layouts the fit really uses, and compares.
One case runs with every test run: a typist that often misses up and down too. Its tail below the lowest row comes back too large (0.030 > 0.043, see below), those to the left and the right within
0.7 points. The table is from the longer run:

| Known shape | Wrong keys put right, true > found | Wrong keys a letter: known typist > typist fitted to it | left | right |
|---|---|---|---|---|
| bell curve | 0.91 > 0.89, 0.85 > 0.84, 0.46 > 0.45 | 0.069 > 0.067, 0.066, 0.068 | 0.010 > 0.009 to 0.011 | 0.058 > 0.056 to 0.057 |
| short tail to the right | 0.92 > 0.88, 0.87 > 0.82, 0.48 > 0.47 | 0.038 > 0.039, 0.040, 0.040 | 0.011 > 0.013 to 0.014 | 0.026 > 0.024 to 0.025 |
| long thin tails | 0.91 > 0.90, 0.86 > 0.85, 0.47 > 0.45 | 0.060 > 0.055, 0.056, 0.059 | 0.019 > 0.018 to 0.021 | 0.040 > 0.036 to 0.038 |

The three numbers: every wrong word mended, only the keyboard's corrections, every second wrong word mended.

The error: the share of touches beyond the left or the right edge of the key is at most 0.4 percentage points off, the whole shape at most 1.0 point at any place.
Half a hundredth of a key of that is the phone's rounding. The typist fitted to it makes 8 % fewer to 6 % more wrong keys.
Below the lowest row the tail comes out 1.4 to 1.7 times too large: the letters above the space bar miss it more often than the others of their row, and a word split in two is mended more often than one with a wrong key.
With long tails 1 to 3 letters in 1,000 are also taken for another letter meant, where there is none.
Not checked: a finger that aims differently when its owner is not going to mend the word, and spelling errors with the key beside the right one.

## Run

    ./gradlew :app:fitTypist -PsimLogs=<folder>
    ./gradlew :app:simulate -PsimLangs=en,ru,he -PsimProfile=kinds -PsimShapes=all -PsimThreads=3
    ./gradlew :app:simulate -PsimProfile=fitted -PsimTexts=<folder>      # <folder>/<lang>/*.tsv of tools/talk
    ./gradlew :app:simulate -PsimFit=<file>                              # another fit

Some measurements run only when asked, by the environment: `SLIP_COST=4` (`SlipCostEvalTest`: which slips leave the most words wrong),
`TOUCH_CHECK=<fit>;<fit>` (`FitLoopEvalTest`: where a typist lands), and with a number of seeds `FIT_LOOP=2` (`FitLoopEvalTest`) and `MIXED_SLIPS=6`
(`MixedSlipsEvalTest`: English words in mixed messages by kind of slip, and the same presses elsewhere).

The folder of texts must be outside the repository. The report about them has counts and single words only.
