# Screenshot tests

The keyboard and Settings are drawn on the JVM, without a phone or an emulator, on phones and
tablets held upright and turned, in split screen, light and dark, in Hebrew (right to left) and with
a large font (#261). Each image is compared with a golden image kept in the repository: a screen that
looks different fails CI until the golden image is updated on purpose.

- **Tools:** [Robolectric](https://robolectric.org) builds and draws the real views
  (`@GraphicsMode(NATIVE)`), [Roborazzi](https://github.com/takahirom/roborazzi) saves and compares
  the images. Versions are in `gradle/libs.versions.toml`.
- **Tests:** `app/src/test/java/.../screenshots/`. `KeyboardScreenshotTest` starts the real keyboard
  service and shows its input view at the bottom of an empty window as wide as the screen;
  `SettingsScreenshotTest` opens `SettingsActivity` on a page. It is in `app/src/testFull/java/` (#180):
  it draws the Debug and update pages, which the Google Play build does not have, so it runs in the
  debug build's tests only. The screenshots run on the debug build, as before.
- **Golden images:** `app/src/test/screenshots/keyboard/<screen>/<device>_<look>.png` and
  `app/src/test/screenshots/settings/<page>/<device>_<look>.png`, at half size.

## Record and verify

```sh
./gradlew :app:verifyRoborazziDebug    # compare with the golden images (what CI runs)
./gradlew :app:recordRoborazziDebug    # draw the images again and keep them as the new golden ones
./gradlew :app:compareRoborazziDebug   # draw them and show what changed, without failing
```

The screenshot tests run only with these tasks (or with `-Pscreenshots`); `testDebugUnitTest` alone
leaves them out, so the other unit tests stay fast. One image or a few:

```sh
./gradlew :app:testDebugUnitTest -Pscreenshots -Proborazzi.test.record=true --tests "*KeyboardScreenshotTest*letters_en/phone_*"
```

(`-Proborazzi.test.verify=true` checks them instead. In PowerShell, quote it:
`"-Proborazzi.test.record=true"`, or PowerShell splits it at the dot.)

After a change to how a screen looks:

1. Run `recordRoborazziDebug`.
2. Look at every changed image (`git status`, `git diff --stat`), not just the one you meant to
   change: a change to a shared view shows up in many images.
3. Commit the images with the change, and say in the pull request which screens changed and why.

**The comparison is exact (#681).** One pixel that differs, in any colour channel, fails the image:
there is no tolerance (`screenshotOptions` and `ExactImageComparator` in `ExactCompare.kt`). It was
measured on 1013 images that Windows and CI's Linux draw every picture pixel for pixel alike, and that
two full records on one machine are byte-identical. The old tolerance (0.2% of the pixels, a distance
and a one-pixel shift) let real changes through: a key that turned from a pill into a circle, a comma
key without its microphone mark (a box of 11x15 pixels). A failing check prints a line with the count
and the box on the console of the Gradle run, behind the name of the test; the picture's path is the
bracketed parameter of that name (`[settings/ai/phone_dark]`):

```
...SettingsScreenshotTest.settings[settings/ai/phone_dark]: SCREENSHOT DIFF: 36 px differ in a 6x6 box at the bottom right (x 500..505, y 1000..1005 of 616x1336)
```

The same line is in the test report (`reports/screenshots/index.html`, the test's standard error), and
Roborazzi writes the `*_compare.png` of the image. A picture of another size (a page that grew) is
stopped by Roborazzi itself before it compares: its line "The image size is changed. actual = ...,
golden = ..." goes to the console too. `ExactCompareTest` keeps the rule: one changed pixel fails, a
larger or a smaller picture fails. Measured on Windows and on CI's Linux only; macOS was not
measured, so a macOS record may differ in some pixels: take CI's images then.

If CI fails on an image you recorded on another system, take CI's image: the `screenshot-diffs`
artifact of the failed run has `*_actual.png` for each changed image, next to `*_compare.png` (golden,
new, and the difference).

**When Roborazzi, the JDK, the Android SDK or the runner image is updated** and many images change at
once (text edges, shadows), do not mix it with another change. Make a pull request of its own that
holds only the update and the re-recorded images, look at a few of the changed images and at the
count (anti-aliasing shows as a thin difference along edges), and say so in the description. Every
other open pull request then updates from master and, where it still differs, records again.

**Record twice to check the state.** Two `recordRoborazziDebug` runs one after the other must give
identical files (`git status` shows nothing after the second run when the first was committed). If they
do not, a test leaks state into the next one (preferences, a singleton): reset it in that test, do not
loosen the comparison.

## When CI fails

The step **Screenshot tests** fails when an image changed or a layout check failed. Download the
`screenshot-diffs` artifact of the run:

- `outputs/screenshots_comparison/.../*_compare.png`: the golden image, the new one and the difference;
- `reports/roborazzi/index.html`: every image of the run, changed ones first;
- `reports/screenshots/index.html`: the test report. A layout check failure names the screen, the
  view and the problem there.

## What is drawn

| Screen | Devices | Looks |
|---|---|---|
| Keyboard letters (English) | all 7 | light, dark, large font, largest font |
| Keyboard letters (Hebrew) | all 7 | right to left |
| Keyboard letters (Russian; Hebrew right to left) with their corner hints (#266) | phone, split screen | large font, largest font |
| Keyboard: Russian letters, digits, symbols, one-handed, emoji panel, tools panel, open tool row, editing panel | phone, phone turned, large tablet turned | light, dark |
| Keyboard: the choice of modes (#1123), `keyboard/modes/` | phone, phone turned, large tablet turned; phone | light, dark; right to left |
| Keyboard: tools panel (#267) | split screen; phone | light; right to left, large font |
| Keyboard: tools panel in Russian, with the translated tool names (#600) | split screen; phone | light; large font |
| Keyboard: open tool row (#289) | phone | right to left |
| Keyboard: open tool row with five narrower pins, Clipboard last (#463) | split screen; phone | light, dark; large font, largest font |
| Keyboard: clipboard panel with three cards, one pinned, and the ABC key (#462) | phone | light, dark, right to left, largest font |
| Keyboard: the same clipboard panel on a picture theme (Sunset): ABC is drawn with the function keys' palette (the harness draws no picture, so the glass shows no picture through it; AbcButtonTest checks it is see-through) (#462) | phone | light |
| Keyboard: the same clipboard panel with mechanical SA keycaps: ABC takes the keys' shape (#462) | phone | light |
| Keyboard: emoji panel, its bar with the ABC key (#462) | phone | right to left, largest font |
| Keyboard (Hebrew): the strip offering the text forms of 🙂 | phone | right to left |
| Settings: My typing with made-up numbers (#1179), its top and its end, `settings/my_typing/`, `settings/my_typing_keys/`; in Russian `settings/my_typing_ru/`, `settings/my_typing_keys_ru/`; before anything was typed `settings/my_typing_empty/` | phone, large tablet turned; the empty page phone only | light, dark, right to left, right to left dark; Russian light, dark, and its top with the largest font; the empty page light, dark, right to left |
| Settings: the sounds cut from a recording, one picked, and cutting by hand from nothing (#702), `settings/sound_cut/`, `settings/sound_cut_hand/`; in Russian also an edge being dragged to a quiet spot, `settings/sound_cut_ru/`, `settings/sound_cut_hand_ru/`, `settings/sound_cut_drag_ru/` | phone | light, dark, right to left; light |
| Settings: a stray click left out of the sounds cut (#696), its grey band and its line to hear it and take it back, `settings/sound_cut_left/`, `settings/sound_cut_left_ru/` | phone | light, dark, right to left; light |
| Settings: choosing the part of a 4:32 file for My sounds (#702), just opened and with two places cut out, `settings/sound_part/`, `settings/sound_part_cut/`; in Russian, `settings/sound_part_ru/`, `settings/sound_part_cut_ru/`; My sounds in Russian (#711), `settings/my_sounds_ru/` | phone | light, dark, right to left; light |
| Keyboard: both sides of every gallery theme, Light mode above Dark mode (#311), `keyboard/theme_sides/phone_<theme id>` | phone | light |
| Keyboard: each Key letters style (Dial, Blade, Block, Circuit, Organic) on the English, Russian and Hebrew letters, the light side with small letters above the dark side with capitals (#487), `keyboard/letter_styles/phone_<style>_<language>` | phone | light |
| Settings: Keys & look's Key letters cards, Dial picked, with the live keyboard (#487), `settings/keys_letters/` | phone | light, dark, right to left |
| Settings: Learned words with its Names section (#811): a few words, then the names the keyboard offers and one an undo stopped, each with its state, `settings/learned_names/` (the Hebrew page over English names); in Russian, `settings/learned_names_ru/` | phone | light, dark, right to left, right to left dark; light, dark, font 200% |
| Keyboard: each skin (Space mission, Hazard lab, Industrial) whole, with its key colors, decorations, deck and font, on the English, Russian and Hebrew letters (#494), `keyboard/skins/phone_<skin>_<language>` | phone | dark |
| Keyboard: every skin with the emoji and clipboard panels open, its deck, bar and colors under them; the New Year skins (#535) keep their snowflakes and fir branch there (#520), `keyboard/skins/phone_<skin>_emoji`, `phone_<skin>_clipboard` | phone | dark |
| Keyboard: every skin on the digits and symbols pages, where its marks, textures and legends land on the other pages (#520), `keyboard/skins/phone_<skin>_digits`, `phone_<skin>_symbols` | phone | dark |
| Keyboard: the skins engine on its own: every key outline, the cap effects, marks and captions, every deck texture, and deck layers, glow and frames (#494), `keyboard/skins/engine_outlines`, `engine_effects`, `engine_decks`, `engine_deck_frames` | phone | dark |
| Settings: Keys & look's Skins cards, Space mission worn, with its decorations and background switches and the live keyboard (#494), `settings/keys_skins/` | phone | light, dark, right to left |
| Settings: Keys & look's Skins cards scrolled to the New Year cards, Red and gold worn, so their previews show the real letter colours (#535), `settings/keys_skins_newyear/` | phone | light, dark, right to left |
| Keyboard: the spelling and punctuation check's chip on the bar and its open list (English, Russian, Hebrew), and the "Checking…" sign (#126), `keyboard/text_check/` | phone | light (English), dark (Russian), right to left (Hebrew) |
| Keyboard with a case above a 48dp navigation bar (#323): every case style; one-handed and the editing panel with the aluminium case, `keyboard/case_nav_bar/` | phone | light, dark |
| Keyboard: lens mode for low vision, the finger on a letter of the lowest letter row and the lens above it, the key outlined, the emoji key in its place, `keyboard/lens_en/`; in Hebrew, `lens_he/` (#401) | phone | light; right to left |
| Keyboard: the panels' longer messages (#883): the Fix & style panel in Russian after a model that did not load, `keyboard/style_failed_ru/`; the Translate panel in Hebrew asking for a language pack, `keyboard/translate_pack_he/` | phone | light, large font; right to left |
| Keyboard: lens mode on the top letter row, the lens beside the finger, `keyboard/lens_top_en/`; a held key's extra characters picked with the lens, `lens_extras_en/` (#401) | phone | light |
| Settings: Keys & look's lens mode settings, the lens's offset above the finger, its hold time (#682) and Speak the key in focus (#401), `settings/keys_lens/`; in Russian, `settings/keys_lens_ru/` | phone | light, right to left; light |
| Settings in Russian (#604): the home list, Keys & look (top, Realism and fonts) and Typing, every label and theme enum name from the strings, `settings/home_ru/`, `settings/keys_ru/`, `settings/keys_realism_ru/`, `settings/keys_fonts_ru/`, `settings/typing_ru/`, `settings/typing_lang_ru/` | phone | light |
| Settings: Typing's Keyboard mode, upright and sideways (#1123), `settings/typing_mode/`; in Russian, `settings/typing_mode_ru/` | phone | light, dark, right to left; light |
| Settings home | all 7 | light, dark, right to left, large font |
| Settings home in Debug mode: Done and Send logs under the try field (#85), `settings/home_debug/` | phone | light, dark, right to left |
| Settings home with its announcement (the new key sounds, a Carved stone keys picture) and a "Did you know?" tip above the categories (#181), `settings/home_cards/`; every other Settings image has both cards closed | phone | light, dark, right to left |
| Settings: crash card, Help & feedback, About | phone, phone turned, large tablet turned | light, dark |
| Settings: the page "Help make Typegrain better" | phone, phone turned, small tablet, large tablet turned | light, dark, right to left |
| Settings: the first start's wizard (#1180), each of its pages, the first also after a visit to Android's list with the keyboard still off (#1243), and Choose on the fourth, `settings/wizard/` | phone; phone turned, small tablet, large tablet turned | light, dark, right to left, 130 % font in both directions, Russian (light, dark, 130 %); light |
| Settings: "Send crash reports automatically" pointed out (its Turn it on) | phone | light, dark |
| Settings: Emoticons ↔ emoji, top of the page | phone | light, dark, right to left |
| Settings: Emoticons ↔ emoji, end of the page (emoji to text, kaomoji) | phone | light, right to left |
| Settings: the feedback form, new and empty | phone | light, dark, right to left |
| Settings: Themes, with the live keyboard (System mode) | phone | light, dark, right to left |
| Settings: Themes in Light mode on a dark phone, Dark mode on a light phone, AMOLED (#311) | phone | dark; light; light and right to left |
| Settings rows that lead somewhere, with descriptions that fill two lines or are cut short (#271), `settings/nav_row/` | phone | light, dark, right to left, large font |
| Settings: Toolbar buttons (#24), the default bar full with each tool's arrows and switch, then its end with the tools only in the tools panel and Reset to default, `settings/toolbar_buttons/`, `settings/toolbar_buttons_end/` | phone | light, dark, right to left |
| Settings: Languages (#476) and the page of one language with its layouts and the keys drawn, `settings/languages/`, `settings/language/`; in Russian, `settings/languages_ru/`, `settings/language_ru/`; with only one language on, `settings/languages_one/` | phone, large tablet (light) | light, dark, right to left, 200 % font in both directions; light, 200 % font; light, right to left |
| Settings: the languages to download (#955): the list with an update, a download on its way and one that failed, `settings/language_packs/`; before the list was asked for, `settings/language_packs_ask/` | phone | light, dark, right to left, 200 % font in both directions; light, right to left |

The screenshots show the app as released, with a crash relay: each test sets an address that never
resolves in place of the build's (`RelayShown`, through `CrashRelay.urlForTests`) and clears it after,
so nothing is sent and the build itself is the same whichever tasks run. The first-run step is marked
as shown before each Settings image, so it never opens by itself over the page being drawn.

Devices (`Device` in `ScreenConfig.kt`): phone 411x891dp, small tablet 600x960dp (sw600dp), large
tablet 800x1280dp, each upright and turned, and split screen (411x400dp). Looks (`Look`): light,
dark, Hebrew right to left, font size 130% (large) and 200% (largest, for the keys' labels only;
also with Hebrew).

Text that changes with every build (the build time and commit on About, the number of change notes)
is replaced by a fixed placeholder before the image is taken (`Capture.kt`).

## Layout checks

Besides the images, every test checks the layout (`LayoutChecks.kt`) and fails on:

- a view that sticks out of its parent (lists and scrolling views excepted), or text wider or taller
  than its view;
- a key whose touch area is less than 40dp tall, a letter key less than 30dp wide, or a bottom-row
  key less than 16dp wide (the keyboard's own floor);
- a keyboard taller than its window;
- one-handed mode's side buttons more than 48dp from the keys, or its strip overlapping them (#268;
  `OneHandedPlacementTest` checks this on every device, both sides, left to right and right to left);
- a key whose label's letters overlap the hint or icon in its corner, as drawn (#266);
- a tools panel without a tile for every tool, a tile less than 48dp each way, a tile that cannot be
  shown whole on screen or by scrolling, or a grid that scrolls with rows taller than its tiles need
  (#267);
- a Settings page with less than 120dp of the window, or whose end cannot be scrolled to;
- a row's text drawn less than 8dp from the chevron at its end (#271);
- a Settings page on a tablet whose content is wider than 720dp, narrower than 600dp where the
  window has room, or not centred; on a phone, either way up, sides other than 16dp (#270).

## Add a screen

Add an entry to `KeyboardScreen` or `SettingsScreen` and the step that opens it, run
`recordRoborazziDebug`, look at the new images and commit them. Keep the full matrix for the main
screens only, so the set stays small enough to review.
