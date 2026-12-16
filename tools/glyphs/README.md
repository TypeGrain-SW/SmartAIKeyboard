# Key letter skeletons (#487)

`make_skeletons.py` builds `app/src/main/assets/glyphs/skeletons.txt`: the centre lines of every
letter and digit the shipped layouts show on a key, small and capital. The keyboard draws the Key
letters styles (Dial, Blade, Block, Circuit, Organic; `ui/letters` in the app) from them. A
character without a centre line is drawn in the legend font.

The file is committed; run the tool again only when a layout gains letters or the tracing changes.

## Fonts

Not in the repository. Download them from Google Fonts or the Noto project:

| Font | File | Version | License |
|---|---|---|---|
| Noto Sans Regular | `NotoSans-Regular.ttf` | 2.015 | SIL Open Font License 1.1 |
| Noto Sans Hebrew Regular | `NotoSansHebrew-Regular.ttf` | 3.001 | SIL Open Font License 1.1 |

- Noto Sans: https://fonts.google.com/noto/specimen/Noto+Sans (https://github.com/notofonts/latin-greek-cyrillic)
- Noto Sans Hebrew: https://fonts.google.com/noto/specimen/Noto+Sans+Hebrew (https://github.com/notofonts/hebrew)

The centre lines are made from the fonts, so the asset is under the fonts' license too: its credit
and the license text are in `app/src/main/assets/glyphs/NOTICE.txt` (shown on Settings > Open source)
and the repository's `NOTICE`. Another font or version gives other lines: update both when it changes.

## Run

Python 3.11 or newer with numpy, scipy, scikit-image and Pillow:

```
python -I tools/glyphs/make_skeletons.py --font-latin NotoSans-Regular.ttf --font-hebrew NotoSansHebrew-Regular.ttf
```

It writes 161 characters, about 32 KB. The format is described at the top of the script.
