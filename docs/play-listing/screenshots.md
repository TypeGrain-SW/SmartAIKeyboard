# Google Play screenshots: plan

> **Draft for review (#63).** Nothing here is uploaded. The images are made on demand and are not committed.

## Play's rules

From Play Console Help, *Add preview assets to showcase your app* (read on 2026-12-12):

- **Phone:** 2 to 8 screenshots, PNG or JPEG, up to 8 MB each, each side 320 to 3,840 px, 9:16 portrait or 16:9 landscape, the long side at most 2.3 times the short one. At least 2 are needed to publish.
- **7" and 10" tablets** (optional): at least 4 and up to 8 per device type, each side 1,080 to 7,680 px, 9:16 or 16:9.
- **Recommendations:** an app needs at least 4 screenshots of at least 1080 px, portrait at least 1080 x 1920, to be shown in Play's recommendations.
- **Content:** a tagline takes at most 20% of the image. No "Best", "#1", "Top", "New", "Sale" or similar, no calls to action ("Download now", "Try now"), no store badges, no device frames, no fingers on the screen.

## Why the goldens need composing

The golden images in `app/src/test/screenshots/` are drawn at half size (`Capture.kt`: `resizeScale = 0.5`):

- **Phone:** 616 x 1336. That is within Play's ratio rule (2.17 < 2.3) but not 9:16, and below the 1080 x 1920 that recommendations need. The keyboard shots are also mostly an empty window above the keyboard.
- **Tablets:** 600 x 960 (7") and 800 x 1280 (10"). Below Play's 1,080 px minimum for tablets, and not 9:16.

`tools/make_play_screenshots.py` (Pillow, which `tools/make_launcher_icon.py` already uses) turns each shot below into a **1080 x 1920 PNG without alpha**:

1. `crop: keyboard` cuts the empty window off above the keyboard; `crop: full` keeps the whole page.
2. It scales the shot into the canvas, with rounded corners, on the icon's dark background (`#132229`).
3. With `--lang`, it draws that language's caption in a band at the top: 320 px, 1/6 of the height, so under Play's 20%.
4. It checks the result against the rules above and stops if any image breaks them.

```sh
python tools/make_play_screenshots.py                                   # no captions
python tools/make_play_screenshots.py --lang en --font Rubik-Regular.ttf
python tools/make_play_screenshots.py --lang ru --font Rubik-Regular.ttf
python tools/make_play_screenshots.py --lang he --font Rubik-Regular.ttf  # needs Pillow with libraqm
```

Rubik (Google Fonts, SIL OFL 1.1, one of the app's key fonts) has Latin, Cyrillic and Hebrew letters, so one font works for all three captions. The script stops for Hebrew if Pillow has no libraqm, because without it the Hebrew letters would be drawn in the wrong order. Use a Pillow build with libraqm, or upload the Hebrew set without captions.

**Files produced** (under `build/`, which git ignores):

- `build/play-screenshots/<lang>/phone/01-keyboard-letters_en-phone_light.png` to `08-...`
- `build/play-screenshots/<lang>/tablet7/09-...` to `12-...`
- `build/play-screenshots/<lang>/tablet10/13-...` to `16-...`

`<lang>` is `en`, `ru`, `he`, or `none` without `--lang`.

**Sharper images (optional).** Scaling a half-size golden up to 1080 px softens it a little. For crisper store images, record the chosen screens once at full size: set `resizeScale = 1.0` in `Capture.kt` locally, run `recordRoborazziDebug` for them, compose, then throw the change and the images away. Golden images in git stay at half size.

## The shots

The script reads this table. Edit it here, between the markers, and keep each caption to one short line with no `|`. Captions follow the listing texts and the rules above. The Hebrew captions use only Hebrew letters, digits and AMOLED.

<!-- shots:start -->
| # | Set | Golden (under `app/src/test/screenshots/`) | Crop | EN | RU | HE |
|---|---|---|---|---|---|---|
| 1 | phone | `keyboard/letters_en/phone_light.png` | keyboard | Autocorrect that learns how you type, on your phone | Автозамена, которая учится прямо на телефоне | תיקון אוטומטי שלומד איך אתם מקלידים, על הטלפון |
| 2 | phone | `keyboard/letters_ru/phone_dark.png` | keyboard | English, Russian and Hebrew: swipe the space bar to switch | Английский, русский и иврит: язык меняется свайпом по пробелу | אנגלית, רוסית ועברית: מחליקים על הרווח כדי להחליף שפה |
| 3 | phone | `keyboard/letters_he/phone_rtl_he.png` | keyboard | Hebrew keys, right to left | Иврит, справа налево | מקלדת עברית, מימין לשמאל |
| 4 | phone | `keyboard/tools/phone_light.png` | keyboard | Translate, Fix & style, clipboard and more above the keys | Перевод, правка текста, буфер обмена и другое над клавишами | תרגום, תיקון וסגנון, לוח העתקה ועוד, מעל המקשים |
| 5 | phone | `settings/themes/phone_light.png` | full | More than 80 themes, with light, dark and AMOLED modes | Больше 80 тем: светлый, тёмный и AMOLED-режим | יותר מ-80 ערכות נושא, במצב בהיר, כהה או AMOLED |
| 6 | phone | `settings/keys_fonts/phone_light.png` | full | Key shapes, cases and 25 fonts for the letters | Формы клавиш, корпуса и 25 шрифтов для букв | צורות מקשים, מארזים ו-25 גופנים לאותיות |
| 7 | phone | `keyboard/case_nav_bar/phone_letters_wood_dark.png` | keyboard | Mechanical keycaps in a wooden case | Механические колпачки клавиш в деревянном корпусе | כיסויי מקשים מכניים במארז עץ |
| 8 | phone | `keyboard/emoji/phone_dark.png` | keyboard | Emoji panel with recent emoji and skin tones | Панель эмодзи: недавние и оттенки кожи | לוח אימוג'י עם האחרונים וגווני עור |
| 9 | tablet7 | `keyboard/letters_en/tablet7_light.png` | keyboard | Autocorrect that learns how you type | Автозамена, которая привыкает к вашему набору | תיקון אוטומטי שלומד איך אתם מקלידים |
| 10 | tablet7 | `keyboard/letters_he/tablet7_rtl_he.png` | keyboard | Hebrew keys, right to left | Иврит, справа налево | מקלדת עברית, מימין לשמאל |
| 11 | tablet7 | `keyboard/letters_en/tablet7_dark.png` | keyboard | Light and dark themes | Светлые и тёмные темы | ערכות נושא בהירות וכהות |
| 12 | tablet7 | `settings/home/tablet7_light.png` | full | Every setting in one place | Все настройки в одном месте | כל ההגדרות במקום אחד |
| 13 | tablet10 | `keyboard/letters_en/tablet10_light.png` | keyboard | Autocorrect that learns how you type | Автозамена, которая привыкает к вашему набору | תיקון אוטומטי שלומד איך אתם מקלידים |
| 14 | tablet10 | `keyboard/letters_he/tablet10_rtl_he.png` | keyboard | Hebrew keys, right to left | Иврит, справа налево | מקלדת עברית, מימין לשמאל |
| 15 | tablet10 | `keyboard/letters_en/tablet10_dark.png` | keyboard | Light and dark themes | Светлые и тёмные темы | ערכות נושא בהירות וכהות |
| 16 | tablet10 | `settings/home/tablet10_light.png` | full | Every setting in one place | Все настройки в одном месте | כל ההגדרות במקום אחד |
<!-- shots:end -->

## Why these, and what was left out

- **Phone 1-3** show the three languages that have their own keys and dictionaries today, in a light and a dark theme.
- **Phone 4** is the tools grid: Fix & style, Translate, Fix errors, Punctuation, Clipboard, Edit text, One-handed, Picture to art and Draw me.
- **Phone 5-7** show the look: themes, key shapes, cases and fonts.
- **Phone 8** shows the emoji panel.

Left out on purpose:

- `keyboard/style_own/*`: the panel shows "This field's text cannot be read" and "Download the model first", test states that look like errors.
- `settings/ai/*`: shows a test model's name and the test phone's NPU details.
- `settings/debug/*`, `settings/token_guide*/*`, `settings/about_update/*`: Debug mode, the GitHub token and the self-update are not meant for the Play build (#180).
- `settings/crash_card/*`: a crash on the store page sends the wrong message.
- `docs/images/*.png` (the README's phone screenshots): they show the app's old name and a real status bar.

Good alternates: `keyboard/tool_row/phone_light.png` (one-tap tools on the bar), `keyboard/edit_panel/phone_light.png`, `keyboard/one_handed/phone_light.png`, `keyboard/picture_art/phone_light.png`, `settings/home/phone_light.png`, `settings/help_us/phone_light.png` (the first-run page that says what a crash report holds). Its "Never sent: anything you type, in any mode" is about crash reports; on a store page, out of that context, it would also seem to cover the opt-in corrected words, so do not use it as a screenshot without that context.

**Missing shots worth adding later** (a test screen each, see `docs/screenshot-tests.md`): a suggestion strip with a corrected word, the Translate panel with a translation, and the clipboard history. Real typing makes the strongest first screenshot, and the goldens have none.

## Other graphics Play asks for

| Asset | Rule | Status |
|---|---|---|
| App icon | 512 x 512, 32-bit PNG | Ready: `docs/brand/logos/google-play-icon-512.png` (Sky). |
| Feature graphic | 1024 x 500, JPEG or 24-bit PNG without alpha; required | **Missing.** `docs/brand/social/typegrain-social-preview.png` is 2:1, not 1024 x 500. It also shows the earlier mark and says "OPEN SOURCE", while the licence is source-available, noncommercial. It needs new art. |
| Promo video | Optional, a YouTube link | None. |
