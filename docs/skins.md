# Skins

A skin (#494) is a whole look in one pick: colors per kind of key, key shape and corner, sculpted rows,
cap effects, decorations, a deck behind the keys and a legend font. It is pure data
(`ui/theme/skins/`); the keycap and the deck drawable turn it into paths and pixels once per size.

## The engine

| Part | Kotlin | What it gives a skin |
|---|---|---|
| Colors per key | `KeyboardTheme.roles`, `Spread.SCATTER` | a palette per `KeyRole` (letter, digit, punct, space, shift, delete, mode, emoji, enter); letters in mixed colors scattered over the rows |
| Shape | `Skin.shape`, `Skin.corner` | any `KeyShape`, with the mockup's own corner (a share of the shorter side) |
| Sculpted rows | `Skin.sculpt`, `CapSculpt` | each row its own cap: side, room above the face and lip, as shares of the key height |
| Outline | `KeyOutline` | rounded, pill, circle, hexagons, bubble, blob and the others; hexagon keys (`HEX_KEY`), keys that interlock in a honeycomb (`HONEYCOMB`), a hand-drawn frame (`ROUGH`) and a chipped stone (`CHIPPED`) |
| Honeycomb | `Honeycomb`, `HoneycombRows` | alike rows of as many keys staggered by half a key (a quarter each way), the hexagons' points reaching into the gap between the rows; every hexagon of the page drawn a little narrower than its cell (`TRIM`); only the keycaps draw past their cells, so every key keeps its own place to touch, and the bottom row stays as it is |
| Cap effects | `CapEffect` | `GlowOutline` (neon, its `strength` setting how bright; the rows do not clip a glow), `Translucent` (clear cap, under-light), `Rim` (metal ring), `Gloss`, `Bevel`, `Halo`, `InnerLine`, `Iridescent` (soap film), `FaceShade` (face lighter at the top), `Texture` (cloudy stone, each key its own part) |
| Decorations | `KeyDecor` | `Stripes` (hazard tape: left, ends, bottom band), `Marks` (star, planet, moon, dot, splatter, chevrons, heart, sparkle, plus, swash, rune, tick, wax seal, ring, crack; in a corner, splashed at the corners, at the ends, round the label, in the middle, in all four corners; on the mockup's chosen keys by `KeySpot`), `Caption` (a small word under the legend, translated) |
| Deck | `DeckLook` | a blend with a texture (scanlines, grid, honeycomb, grain, stars, noise, dots, circuit, hearts, glitter, brushed, wood, parchment), more `layers`, a `glow` and a `frame` (line, chamfer, notched, brackets, wavy, beaded) |
| Strip | `KeyboardTheme.stripText`, `stripDivider` | the suggestion text and divider colors |
| Font | `SkinFont` | any `LegendFont` (downloaded when picked), weight, italic, capitals |

Plain keyboards draw exactly as before: a key with no look of its own (`CapLook.of` returns null) takes
none of the new paths, and all non-skin screenshots stay the same.

## The 27 mockups: what the engine covers

| Mockups | Covered | Not yet |
|---|---|---|
| #480 Space mission, Hazard lab, Industrial | all: built | the mockups' soft drop shadow is the cap's side |
| #478 Hologram HUD, Laser, Phosphor | glow outline, translucency, scanlines/grid deck, HUD frame (notched, brackets), strip colors | a frame round the strip alone |
| #479 Smoked amber, Teal jelly, Pink crystal | translucent caps with under-light, gloss, halo | light that spills from one key onto the next |
| #482 Honeycomb light and dark, Blueprint | all: built, the dark one with interlocking keys | the digit row has its own key width, so it does not interlock; the end key of a staggered row is narrower; Blueprint's dimension line under the space bar |
| #483 Alien membrane, crystal, glyphs | blob outline, glow outline, cloud deck with layers and glow, wavy frame | a script of made-up glyphs (needs our own font) |
| #484 Calligraphy, Parchment, Carved stone | all: built, with EB Garamond and Marck Script (both OFL, Latin and Cyrillic) added to the downloadable fonts | Hebrew letters in the phone's own font (the two fonts have none) |
| #112 Typewriter: black chrome, mint chrome, vintage | round keys with metal rims (existing typewriter shape), wood deck | |
| #122 Pastel bubbles, Sculpted, Soap | pill and bubble outlines, scattered pastel letters, gloss, sculpted rows, iridescent film | |
| #124 Sweet candy, Glow, Mix | circle and pill outlines, gloss, hearts and sparkle marks, hearts and glitter decks, halo | |

Long-press hints: the mockups show none, so the skin screenshots turn them off (and the key reflections,
which the mockups do not draw). The keyboard keeps the user's own setting.

## Fonts

Each skin names its font; with no internet, or before the download ends, the legend falls back to the
system font of the same kind. The mockups' fonts and the ones we use (all OFL or Apache, Latin and Cyrillic;
Hebrew from the system fallback):

| The mockup's kind of font | Typegrain font |
|---|---|
| condensed technical sans (Hazard lab, HUD) | Oswald (downloaded) |
| plain bold sans (Space mission, Industrial) | Sans |
| programmer's monospace (Phosphor) | JetBrains Mono |
| plain monospace (Blueprint) | Mono (on the phone, nothing to download) |
| bold typewriter monospace (Typewriter) | Cousine |
| book serif (Walnut and brass) | PT Serif |
| old-style book serif (Parchment, Carved stone) | EB Garamond (downloaded) |
| calligraphic script (Calligraphy) | Marck Script (downloaded) |
| soft rounded sans (Bubbles, Candy) | Nunito |
| pixel font | Press Start 2P |

The skin screenshots put the font file from `app/src/test/resources/skin_fonts/` on the test phone, so they
show the skin's real font (see NOTICE for its license).

## Adding a skin from its mockup

1. Read the mockup's numbers from its renderer, not the picture: key colors (top, side, legend), corner
   radius against key height, row profile, stripe spacing and width, mark sizes and the keys they sit on.
   One mockup pixel is about a third of a dp on the phone screenshots.
2. Add a `Skin` to a list in `Skins.ALL` (one file per issue, as `Skins480.kt`): a theme whose id starts
   with `skin_`, the palettes per `KeyRole`, `shape` and `corner`, `sculpt` for sculpted rows, `effects`,
   `deck` and `font`. Turn a mockup's chosen keys into `KeySpot(row, col)`: row 0 is the digit row, col
   counts from a row's first letter.
3. Put its name, and any caption, in `values`, `values-ru` and `values-iw` strings.
4. Run `SkinsTest`: every legend and hint needs 4.5:1, also on a pressed key. Where the mockup's color
   fails, deepen it a little and note it next to the palette.
5. Add the skin to `SkinsScreenshotTest` (en, ru, he) and record only those goldens. If it uses a
   downloadable font, add its file and license text to `app/src/test/resources/skin_fonts/` and NOTICE.
6. Put the mockup and the golden side by side and check the colors, marks and font.
7. A look the engine cannot draw is a new `CapEffect`, `KeyDecor`, `MarkKind` or `DeckTexture` entry: add
   it to `SkinEngineScreenshotTest` too.
