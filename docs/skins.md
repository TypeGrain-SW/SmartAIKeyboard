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
| Outline | `KeyOutline` | rounded, pill, circle, hexagons, bubble, oval with a pill space bar (`OVAL_PILL`), blob and the others; orb (a circle, an oval on wide keys), cut (crystal facets) and notches, each key its own; hexagon keys (`HEX_KEY`), keys that interlock in a honeycomb (`HONEYCOMB`), a hand-drawn frame (`ROUGH`) and a chipped stone (`CHIPPED`). A seeded outline mixes a fixed number of its own (`salt`) into the key's seed, so a new outline in the list moves no other's shapes |
| Honeycomb | `Honeycomb`, `HoneycombRows` | alike rows of as many keys staggered by half a key (a quarter each way), the hexagons' points reaching into the gap between the rows; every hexagon of the page drawn a little narrower than its cell (`TRIM`); only the keycaps draw past their cells (the rows of a honeycomb page do not clip them), so every key keeps its own place to touch, and the bottom row stays as it is |
| Cap effects | `CapEffect` | `GlowOutline` (neon, its `strength` setting how bright), `Translucent` (clear cap, under-light), `Rim` (metal ring), `Gloss`, `Bevel`, `Halo` (in the key's cell, or `under` all the keys: blurred, over the gaps and the keys next to it, the cap at full size), `InnerLine`, `Iridescent` (soap film, turned per key with `perKey`, fading inward over `edgeDp` with `fade`), `FaceShade` (face lighter at the top), `Spot` (a soft spot of light low on the cap), `Glint` (a bubble's arc of light and dot), `SparkEdge` (a laser's sparks along the outline), `Facets` (a crystal lit from the top left), `FaceScanlines`, `PressHatch` (a pressed key lights up under hatching), `Texture` (cloudy stone, each key its own part); `KeyEffects.legendGlow` (neon legends, or a drop shadow) |
| Round keys | `KeyShape.TYPEWRITER`, `ANTIQUE` | their own rim, wall and glass dome in the theme's `Metal`; of the cap effects they take only `Halo` (the light on the plate round the key) and `Glint`; a light under them is the deck's `bed` |
| Decorations | `KeyDecor` | `Stripes` (hazard tape: left, ends, bottom band), `Marks` (star, planet, moon, dot, splatter, chevrons, heart, sparkle, plus, swash, rune, tick, wax seal, ring, crack, thin ring; in a corner, splashed at the corners, at the ends, round the label in pairs (outer larger with `FLANK_PAIRS_OUT`), in the middle, in all four corners; on the mockup's chosen keys by `KeySpot`), `Caption` (a small word under the legend, translated), `LightBar` (a glowing strip across the key) |
| Deck | `DeckLook` | a blend with a texture (scanlines, grid, honeycomb, grain, stars, noise, dots, circuit, hearts, heart grid, glitter, brushed, wood, parchment, bubbles), more `layers`, a `glow`, a `frame` (line, chamfer, notched, brackets, wavy, HUD, beaded), which can tint a plate inside it (`fill`) and keep room round the keys (`marginDp`) so it shows, and a `bed` |
| Under the keys | `DeckLook.bed`, `KeyBed` | drawn by the deck where the keys are (`KeyBedDrawable`, redrawn only when they move or change): a blurred light that spills past each key onto the deck and the keys next to it and shows through clear caps, with a hot core; an outer glow from under flat keys; the switch seen through a clear cap; the keys' own halos marked `under` (an empty bed is made for them, with or without a deck): the one way for a glow to spread past a key's cell, drawn before any key so no key paints over another's glow |
| Strip | `KeyboardTheme.stripText`, `stripDivider`, `DeckLook.stripFrame` | the suggestion text and divider colors, and a frame round the strip alone |
| Font | `SkinFont` | any `LegendFont` (downloaded when picked), weight, italic, capitals |

Plain keyboards draw exactly as before: a key with no look of its own (`CapLook.of` returns null) takes
none of the new paths, and all non-skin screenshots stay the same.

## The 35 mockups and the skin engine

| Mockups | Covered | Not yet |
|---|---|---|
| #480 Space mission, Hazard lab, Industrial | all: built | the mockups' soft drop shadow is the cap's side |
| #478 Hologram HUD, Laser, Phosphor | all: built (orb outline, sparks, wide halos, legend glow, HUD strip frame, framed decks with room round the keys, scanlines and hatching on the keys) | the pixel-style letters (a thin monospace stands in) and a dark legend on the pressed phosphor key; the gaps between keys are narrower than the mockups', so the halos meet in them |
| #479 Smoked amber, Teal jelly, Pink crystal | all: built (translucent caps, light and switches under the keys, spot of light, wavy frame, circuit deck) | frosted blur behind the caps; the legends' soft glow |
| #482 Honeycomb light and dark, Blueprint | all: built, the dark one with interlocking keys, the light one's Shift and Enter glowing under the keys (`Halo` `under`) | the digit row has its own key width, so it does not interlock; the end key of a staggered row is narrower; Blueprint's dimension line under the space bar |
| #483 Alien membrane, crystal, glyphs | all: built (cut and notched outlines, facets, thin ring marks, bubbles deck, the `RINGS` glyph script) | the membrane's and glyphs' soft drop shadow |
| #484 Calligraphy, Parchment, Carved stone | all: built, with EB Garamond and Marck Script (both OFL, Latin and Cyrillic) added to the downloadable fonts | Hebrew letters in the phone's own font (the two fonts have none) |
| #112 Typewriter: black chrome, mint chrome, vintage | all: built. Round keys in chrome or gold rims, the light on the plate round each key (`Halo`) and a wide soft band of it under each row (the deck's `bed`), the dome's glint, the space bar's light strip, brushed and wood decks | |
| #122 Pastel bubbles, Sculpted, Soap | all: built. Scattered pastels with gloss, a face deepening downward and bevel, oval soap bubbles with a jelly-candy body (a fading per-key film from the rim inward, a sheen, a rim, a bold highlight arc and a soft glow), rows that tilt (`CapSculpt` of the mockup's profile) | the mockups' frosted blur behind a soap bubble and the soft glow round its legend; Pastel and Sculpted Enter take a dark legend (the mockups' white is 2.3:1) |
| #124 Sweet candy, Glow, Mix | all: built (gloss and white rim, rose-gold rims, hearts and sparkles, heart-grid deck with pink light under the keys, outer glow) | the legends' drop shadow and glow |
| #516 Red brick, Jerusalem stone, Megalith, Forged steel, Forged copper, Verdigris, Bronze, Brass | All eight use `CapEffect.Material`. The fitted andesite blocks reach into the gaps. The copper plates and the steel rivets reflect light from above. | Megalith uses pale inlays for contrast. The app keeps its own key layout, icons and letter sizes. |

### Stone and metal surfaces

`MaterialTextures` generates relief at three samples per dp. `MaterialPainter` shares a 4 MiB cache of
bitmap tiles across keys and keeps the shader and matrix on the key. A new sample is needed only on a
cache miss for a size, finish and seed variant. There are no packaged texture images.

`Skins516Test` checks all 16 variants of the four contrast-adjusted finishes and their Enter keys.
On the Russian phone goldens it also compares the median luminance of the solid part of each digit
with the least favourable pixel in two bands just above and below it. This excludes the bevel and
antialiased edges. `Skins516LayoutTest` compares touch cells at maximum key height and letter size
on the Hebrew, digit and symbol pages.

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
| plain monospace (Blueprint) | Mono (on the phone, nothing to download) |
| bold typewriter monospace (Typewriter) | Cousine |
| book serif (Walnut and brass) | PT Serif |
| old-style book serif (Parchment, Carved stone) | EB Garamond (downloaded) |
| calligraphic script (Calligraphy) | Marck Script (downloaded) |
| soft rounded sans (Bubbles, Candy) | Nunito |
| thin terminal monospace (Phosphor) | Cousine (downloaded; Press Start 2P is too heavy at key size) |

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
   it to `SkinEngineScreenshotTest` too, on a sheet of its own (the older sheets keep the entries they had, so their images do not change).
