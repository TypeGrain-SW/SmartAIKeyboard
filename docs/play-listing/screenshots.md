# Google Play screenshots: plan

> **Draft for review (#63, #675).** Nothing here is uploaded. The images are made on demand and are not committed. Checked against the goldens on `master` on 2026-12-22.

## Play's rules

From Play Console Help, [Add preview assets to showcase your app](https://support.google.com/googleplay/android-developer/answer/9866151) (read again on 2026-12-22):

- **Phone:** 2 to 8 screenshots, PNG or JPEG, up to 8 MB each, each side 320 to 3,840 px, 9:16 portrait or 16:9 landscape, the long side at most 2.3 times the short one (that ratio is from the reading of 2026-12-12). At least 2 are needed to publish.
- **7" and 10" tablets** (optional): at least 4 and up to 8 per device type, each side 1,080 to 7,680 px, 9:16 or 16:9.
- **Recommendations:** an app needs at least 4 screenshots of at least 1080 px, portrait at least 1080 x 1920, to be shown in Play's recommendations.
- **Alt text:** Play asks for one per image, at most 140 characters, not starting with "photo of" or "image of". The shot's caption can serve as it.
- **Content:** a tagline takes at most 20% of the image. No "Best", "#1", "Top", "New", "Sale" or similar, no calls to action ("Download now", "Try now"), no store badges, no device frames, no fingers on the screen.

## Why the goldens need composing

The golden images in `app/src/test/screenshots/` are drawn at half size (`Capture.kt`: `resizeScale = 0.5`):

- **Phone:** 616 x 1336. That is within Play's ratio rule (2.17 < 2.3) but not 9:16, and below the 1080 x 1920 that recommendations need. The keyboard shots are also mostly an empty window above the keyboard.
- **Tablets:** 600 x 960 (7") and 800 x 1280 (10"). Below Play's 1,080 px minimum for tablets, and not 9:16.

`tools/make_play_screenshots.py` (Pillow, which `tools/make_launcher_icon.py` already uses) turns each shot below into a **1080 x 1920 PNG without alpha**:

1. `crop: keyboard` cuts off the empty window above the keyboard and the plain margins beside the keys; `crop: letters` keeps the three letter rows of a skin's golden; `crop: full` keeps the whole page. Up to four goldens joined with `+` are drawn one under the other.
2. It scales the shot into the canvas, with rounded corners, on the icon's dark background (`#132229`).
3. With `--lang`, it draws that language's caption in a band at the top: 320 px, 1/6 of the height, so under Play's 20%.
4. It checks the result against the rules above and stops if any image breaks them.

```sh
python -E tools/make_play_screenshots.py                          # no captions
python -E tools/make_play_screenshots.py --lang en --font Rubik.ttf
python -E tools/make_play_screenshots.py --lang ru --font Rubik.ttf
python -E tools/make_play_screenshots.py --lang he --font Rubik.ttf  # needs Pillow with libraqm
```

Rubik (Google Fonts, SIL OFL 1.1, one of the app's key fonts) has Latin, Cyrillic and Hebrew letters, so one font works for all three captions. The script stops for Hebrew if Pillow has no libraqm, because without it the Hebrew letters would be drawn in the wrong order. Pillow's Windows wheels have libraqm but look for `fribidi-0.dll` on `PATH`; with it there, the Hebrew captions work (checked 2026-12-22). A variable `Rubik.ttf` is drawn at its Medium weight.

**Files produced** (under `build/`, which git ignores):

- `build/play-screenshots/<lang>/phone/01-keyboard-suggestions-en_space_mission.png` to `08-...`
- `build/play-screenshots/<lang>/tablet7/09-...` to `12-...`
- `build/play-screenshots/<lang>/tablet10/13-...` to `16-...`

`<lang>` is `en`, `ru`, `he`, or `none` without `--lang`.

**Sharper images (optional).** Scaling a half-size golden up to 1080 px softens it a little. For crisper store images, record the chosen screens once at full size: set `resizeScale = 1.0` in `Capture.kt` locally, run `recordRoborazziDebug` for them, compose, then throw the change and the images away. Golden images in git stay at half size.

## The shots

The script reads this table. Edit it here, between the markers, and keep each caption to one short line with no `|`. A golden cell holds one path for all languages, or three in the order EN / RU / HE. Captions follow the listing texts and the rules above. The Hebrew captions use only Hebrew letters, digits and AMOLED.

<!-- shots:start -->
| # | Set | Golden (under `app/src/test/screenshots/`) | Crop | EN | RU | HE |
|---|---|---|---|---|---|---|
| 1 | phone | `keyboard/suggestions/en_space_mission.png` / `keyboard/suggestions/ru_dark.png` / `keyboard/suggestions/he_light.png` | keyboard | Autocorrect that learns how you type, on your phone | Автоисправление, которое учится прямо на телефоне | תיקון אוטומטי שלומד איך אתם מקלידים, על הטלפון |
| 2 | phone | `keyboard/skins/phone_jerusalem_stone_en.png` + `keyboard/skins/phone_space_mission_en.png` + `keyboard/skins/phone_forged_copper_en.png` + `keyboard/skins/phone_crystal_rose_en.png` / `keyboard/skins/phone_jerusalem_stone_ru.png` + `keyboard/skins/phone_space_mission_ru.png` + `keyboard/skins/phone_forged_copper_ru.png` + `keyboard/skins/phone_crystal_rose_ru.png` / `keyboard/skins/phone_jerusalem_stone_he.png` + `keyboard/skins/phone_space_mission_he.png` + `keyboard/skins/phone_forged_copper_he.png` + `keyboard/skins/phone_crystal_rose_he.png` | letters | More than 50 skins: stone, metal, crystal, space | Больше 50 скинов: камень, металл, кристалл, космос | יותר מ-50 סקינים: אבן, מתכת, קריסטל, חלל |
| 3 | phone | `keyboard/text_check/list_en_light.png` / `keyboard/text_check/list_ru_dark.png` / `keyboard/text_check/list_he_rtl.png` | full | Suggests spelling and punctuation fixes; you decide | Подсказывает правки в тексте, а решаете вы | מציעה תיקוני כתיב ופיסוק, ואתם מחליטים |
| 4 | phone | `keyboard/letters_ru/phone_dark.png` + `keyboard/letters_he/phone_rtl_he.png` | keyboard | English, Russian and Hebrew: swipe the space bar to switch | Английский, русский и иврит: язык меняется свайпом по пробелу | אנגלית, רוסית ועברית: מחליקים על הרווח כדי להחליף שפה |
| 5 | phone | `keyboard/tools/phone_light.png` / `keyboard/tools_ru/phone_light.png` / `keyboard/tools/phone_rtl_he.png` | keyboard | Translate, Fix & style, clipboard and more above the keys | Перевод, правка текста, буфер обмена и другое над клавишами | תרגום, תיקון וסגנון, לוח העתקה ועוד, מעל המקשים |
| 6 | phone | `settings/my_sounds_draft/phone_light.png` / `settings/my_sounds_draft/phone_light.png` / `settings/my_sounds_draft/phone_rtl_he.png` | full | Your own key sounds, cut from a recording on the phone | Свои звуки клавиш из записи, прямо на телефоне | צלילי מקשים משלכם, מתוך הקלטה, על הטלפון |
| 7 | phone | `settings/keys_fonts/phone_light.png` / `settings/keys_fonts_ru/phone_light.png` / `settings/keys_fonts/phone_rtl_he.png` | full | Key shapes, cases and 27 fonts for the letters | Формы клавиш, корпуса и 27 шрифтов для букв | צורות מקשים, מארזים ו-27 גופנים לאותיות |
| 8 | phone | `keyboard/large_layout_en/phone_light.png` / `keyboard/large_layout_ru/phone_light.png` / `keyboard/large_layout_he/phone_rtl_he.png` | keyboard | Large keys and letters for low vision | Крупные клавиши и буквы для тех, кто плохо видит | מקשים ואותיות גדולים לבעלי ראייה ירודה |
| 9 | tablet7 | `keyboard/letters_en/tablet7_light.png` + `keyboard/letters_he/tablet7_rtl_he.png` + `keyboard/letters_en/tablet7_dark.png` / `keyboard/letters_en/tablet7_light.png` + `keyboard/letters_he/tablet7_rtl_he.png` + `keyboard/letters_en/tablet7_dark.png` / `keyboard/letters_he/tablet7_rtl_he.png` + `keyboard/letters_en/tablet7_light.png` + `keyboard/letters_en/tablet7_dark.png` | keyboard | Keys across the whole tablet, light or dark | Клавиши во всю ширину планшета, светлые и тёмные | מקשים לכל רוחב הטאבלט |
| 10 | tablet7 | `keyboard/skins/phone_jerusalem_stone_en.png` + `keyboard/skins/phone_space_mission_en.png` + `keyboard/skins/phone_forged_copper_en.png` + `keyboard/skins/phone_crystal_rose_en.png` / `keyboard/skins/phone_jerusalem_stone_ru.png` + `keyboard/skins/phone_space_mission_ru.png` + `keyboard/skins/phone_forged_copper_ru.png` + `keyboard/skins/phone_crystal_rose_ru.png` / `keyboard/skins/phone_jerusalem_stone_he.png` + `keyboard/skins/phone_space_mission_he.png` + `keyboard/skins/phone_forged_copper_he.png` + `keyboard/skins/phone_crystal_rose_he.png` | letters | More than 50 skins: stone, metal, crystal, space | Больше 50 скинов: камень, металл, кристалл, космос | יותר מ-50 סקינים: אבן, מתכת, קריסטל, חלל |
| 11 | tablet7 | `keyboard/letters_en/tablet10_land_light.png` + `keyboard/letters_ru/tablet10_land_dark.png` + `keyboard/letters_he/tablet10_land_rtl_he.png` + `keyboard/emoji/tablet10_land_dark.png` / `keyboard/letters_ru/tablet10_land_dark.png` + `keyboard/letters_en/tablet10_land_light.png` + `keyboard/letters_he/tablet10_land_rtl_he.png` + `keyboard/emoji/tablet10_land_dark.png` / `keyboard/letters_he/tablet10_land_rtl_he.png` + `keyboard/letters_ru/tablet10_land_dark.png` + `keyboard/letters_en/tablet10_land_light.png` + `keyboard/emoji/tablet10_land_dark.png` | keyboard | English, Russian, Hebrew and an emoji panel | Английский, русский, иврит и панель эмодзи | אנגלית, רוסית, עברית ולוח אימוג'י |
| 12 | tablet7 | `settings/home/tablet7_light.png` / `settings/home/tablet7_light.png` / `settings/home/tablet7_rtl_he.png` | full | Every setting in one place | Все настройки в одном месте | כל ההגדרות במקום אחד |
| 13 | tablet10 | `keyboard/letters_en/tablet10_light.png` + `keyboard/letters_he/tablet10_rtl_he.png` + `keyboard/letters_en/tablet10_dark.png` / `keyboard/letters_en/tablet10_light.png` + `keyboard/letters_he/tablet10_rtl_he.png` + `keyboard/letters_en/tablet10_dark.png` / `keyboard/letters_he/tablet10_rtl_he.png` + `keyboard/letters_en/tablet10_light.png` + `keyboard/letters_en/tablet10_dark.png` | keyboard | Keys across the whole tablet, light or dark | Клавиши во всю ширину планшета, светлые и тёмные | מקשים לכל רוחב הטאבלט |
| 14 | tablet10 | `keyboard/skins/phone_jerusalem_stone_en.png` + `keyboard/skins/phone_space_mission_en.png` + `keyboard/skins/phone_forged_copper_en.png` + `keyboard/skins/phone_crystal_rose_en.png` / `keyboard/skins/phone_jerusalem_stone_ru.png` + `keyboard/skins/phone_space_mission_ru.png` + `keyboard/skins/phone_forged_copper_ru.png` + `keyboard/skins/phone_crystal_rose_ru.png` / `keyboard/skins/phone_jerusalem_stone_he.png` + `keyboard/skins/phone_space_mission_he.png` + `keyboard/skins/phone_forged_copper_he.png` + `keyboard/skins/phone_crystal_rose_he.png` | letters | More than 50 skins: stone, metal, crystal, space | Больше 50 скинов: камень, металл, кристалл, космос | יותר מ-50 סקינים: אבן, מתכת, קריסטל, חלל |
| 15 | tablet10 | `keyboard/letters_en/tablet10_land_light.png` + `keyboard/letters_ru/tablet10_land_dark.png` + `keyboard/letters_he/tablet10_land_rtl_he.png` + `keyboard/emoji/tablet10_land_dark.png` / `keyboard/letters_ru/tablet10_land_dark.png` + `keyboard/letters_en/tablet10_land_light.png` + `keyboard/letters_he/tablet10_land_rtl_he.png` + `keyboard/emoji/tablet10_land_dark.png` / `keyboard/letters_he/tablet10_land_rtl_he.png` + `keyboard/letters_ru/tablet10_land_dark.png` + `keyboard/letters_en/tablet10_land_light.png` + `keyboard/emoji/tablet10_land_dark.png` | keyboard | English, Russian, Hebrew and an emoji panel | Английский, русский, иврит и панель эмодзи | אנגלית, רוסית, עברית ולוח אימוג'י |
| 16 | tablet10 | `settings/home/tablet7_light.png` / `settings/home/tablet7_light.png` / `settings/home/tablet7_rtl_he.png` | full | Every setting in one place | Все настройки в одном месте | כל ההגדרות במקום אחד |
<!-- shots:end -->

## Why these, and what was left out

- **Phone 1** shows a word being corrected, in each listing's own language: the full suggestions list (#511).
- **Phone 2** shows four skins, one of stone, one of metal, a crystal and Space mission. Only their letter rows, so that all four fit at full width. **54 skins** on `master` on 2026-12-22: the lists in `Skins.ALL` add up to 54, and the goldens recorded for every skin are 54 per language. "More than 50" stays true when more arrive.
- **Phone 3** is the spelling and punctuation check (#126), which only suggests.
- **Phone 4** shows the other two scripts one under the other; phone 1 and 8 have the listing's own language.
- **Phone 5** is the tools grid: Fix & style, Translate, Fix errors, Punctuation, Clipboard, Edit text, One-handed, Lens, Picture to art and Draw me.
- **Phone 6** is My sounds (#542) after a recording is cut. #696 changes how it cuts and what the page shows before saving: if it is in the build, record the golden again and use the new one.
- **Phone 7** shows the look: key shapes, cases and fonts.
- **Phone 8** is Large keys for low vision (#387).
- **Tablets: not in the closed test** (decided 2026-12-22). They are optional, and the plan is kept for later. Four shots each, the fewest Play takes for a tablet set: the keyboard upright in light, Hebrew and dark; the four skins; the turned keyboard in all three languages with the emoji panel; and the Settings home.

**To settle before uploading:**

- **Make the phone set again after the microphone mark is gone.** The small microphone in the comma key's corner marks a voice input that is not built yet (#53). Decided (2026-12-22): #692 hides it until voice input exists. That change records the goldens again; then run the script again for all three languages, and upload only that set. It also picks up the bottom row drawn whole (#630).
- **My sounds in Russian (phone 6).** The Hebrew golden exists (`my_sounds_draft/phone_rtl_he.png`) and is used. The Russian one is missing, so the Russian set shows the English page. `SettingsScreenshotTest` (`app/src/testFull`) needs one entry in `SettingsScreen`:

  ```kotlin
  MY_SOUNDS_DRAFT_RU("my_sounds_draft_ru", SettingsPage.MY_SOUNDS, mySounds = MySoundsShot.DRAFT, russian = true),
  ```

  and `SettingsScreen.MY_SOUNDS_DRAFT_RU` in two lists of `cases()`: `russian` (the phone, light) and `own`. Record it, then name `settings/my_sounds_draft_ru/phone_light.png` as the Russian path of shot 6.
- **The tablets' Settings home in Russian (12 and 16)** is missing too: `HOME_RU` is recorded on the phone only. Add `SettingsCase(SettingsScreen.HOME_RU, Device.TABLET7, Look.LIGHT)` to `cases()`.
- **Skins on a tablet (10 and 14)** are phone goldens. `SkinsScreenshotTest` draws every skin on `Device.PHONE` only, and a tablet's keys are wider for their height. The shot shows the looks, not a tablet's layout. For real ones the test needs a device parameter, for example these four skins on `Device.TABLET7` and `Device.TABLET10`, named by the device instead of `phone_`. Do that before the tablet sets are used.

Left out on purpose:

- `keyboard/style_own/*`: the panel shows "This field's text cannot be read" and "Download the model first", test states that look like errors.
- `settings/home/tablet10_*`: the page is long enough to show the **Debug** row, which the Play build does not have. The 10" set uses the 7" golden of the same page, which ends above that row.
- `settings/ai/*`: shows a test model's name and the test phone's NPU details.
- `settings/debug/*`, `settings/token_guide*/*`, `settings/about_update/*`: Debug mode, the GitHub token and the self-update are not meant for the Play build (#180).
- `settings/crash_card/*`: a crash on the store page sends the wrong message.
- `docs/images/*.png` (the README's phone screenshots): they show the app's old name and a real status bar.

Good alternates: `settings/themes/phone_light.png` and `keyboard/case_nav_bar/phone_letters_wood_dark.png` (both in the plan until 2026-12-22), `keyboard/emoji/phone_dark.png`, `settings/keys_skins/phone_light.png`, `keyboard/lens_en/phone_light.png`, `keyboard/clipboard/phone_light.png`, `keyboard/tool_row/phone_light.png` (one-tap tools on the bar), `keyboard/edit_panel/phone_light.png`, `keyboard/one_handed/phone_light.png`, `keyboard/picture_art/phone_light.png`, `settings/home/phone_light.png`, `settings/help_us/phone_light.png` (the first-run page that says what a crash report holds). Its "Never sent: anything you type, in any mode" is about crash reports; on a store page, out of that context, it would also seem to cover the opt-in corrected words, so do not use it as a screenshot without that context.

**Missing shot worth adding later** (a test screen, see `docs/screenshot-tests.md`): the Translate panel with a translation.

## Other graphics Play asks for

| Asset | Rule | Status |
|---|---|---|
| App icon | 512 x 512, 32-bit PNG | Ready: `docs/brand/logos/google-play-icon-512.png` (Sky). |
| Feature graphic | 1024 x 500, JPEG or 24-bit PNG without alpha; required. Key elements near the centre, none in the cut-off edges; no pure white, black or dark gray; few fine details | **Ready:** [`feature-graphic.png`](feature-graphic.png), the owner's own picture (chosen 2026-12-22; 1024 x 500, RGB, no alpha). See below. |
| Promo video | Optional, a YouTube link | None. |

**The feature graphic.** The Typegrain logo and name with "AI SMART" under them, and three keyboards that spell "AI SMART" on their keys: steampunk brass on the left, cut diamond in the middle, quilted black leather on the right, each with a green "I" key. **The text in it is English in all three listings**: the same file goes into the English, Russian and Hebrew listing. Its alt text for Play (at most 140 characters): "The Typegrain logo above three keyboards, steampunk brass, diamond and black leather, with AI SMART on their keys".

- The keyboards are drawn pictures, not screenshots. Diamond (`diamond_platinum`) and quilted leather (`quilted_red`) are skins on `master`.
- **Steampunk is not on `master` yet (2026-12-22).** The steampunk typewriter skins are in the open pull request #556. They must be in the build before the listing goes public, or the picture promises something that the app does not have.
