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
| Outline | `KeyOutline` | rounded, pill, circle, hexagons, bubble, oval with a pill space bar (`OVAL_PILL`), blob and the others; orb (a circle, an oval on wide keys), cut (crystal facets) and notches, each key its own; hexagon keys (`HEX_KEY`), keys that interlock in a honeycomb (`HONEYCOMB`), a hand-drawn frame (`ROUGH`) and a chipped stone (`CHIPPED`); a kind of key's own outline (`Skin.outlines`, #612: a pill Enter among round keys), which goes with the skin's outline (a new shape drops it), not with the decorations. A seeded outline mixes a fixed number of its own (`salt`) into the key's seed, so a new outline in the list moves no other's shapes |
| Honeycomb | `Honeycomb`, `HoneycombRows` | alike rows of as many keys staggered by half a key (a quarter each way), the hexagons' points reaching into the gap between the rows; every hexagon of the page drawn a little narrower than its cell (`TRIM`); only the keycaps draw past their cells (the rows of a honeycomb page do not clip them), so every key keeps its own place to touch, and the bottom row stays as it is |
| Cap effects | `CapEffect` | `GlowOutline` (neon, its `strength` setting how bright), `Translucent` (clear cap, under-light), `Rim` (metal ring), `Gloss`, `Bevel`, `Halo` (in the key's cell, or `under` all the keys: blurred, over the gaps and the keys next to it, the cap at full size), `InnerLine`, `Iridescent` (soap film, turned per key with `perKey`, fading inward over `edgeDp` with `fade`), `FaceShade` (face lighter at the top), `Spot` (a soft spot of light low on the cap), `Glint` (a bubble's arc of light and dot), `SparkEdge` (a laser's sparks along the outline), `Facets` (a crystal lit from the top left), `FaceScanlines`, `PressHatch` (a pressed key lights up under hatching), `Texture` (cloudy stone, each key its own part); for #613 `ShellFan` (pressed powder's ridges fanning up from the bottom), `Shimmer` (specks), `Dome` (the face shaded round a light: a pearl, a glass Enter), `GlassBlock` (a faceted glass block holding a liquid) and `Drops` (water beads kept off the legend, or one drop of caramel at a set place); for #612 `Stitch` (a stitched seam inside the edge), `Quilt` (diamond quilting with stitched creases), `Sunburst` (a watch dial's rays, lit on two sides), `HourMarks` (a dial's twelve marks, on round faces only), `Knurl` (a knurled bezel), `Pave` (a halo of set stones) and `BalanceWheel` (a watch's wheel between the legend and the face's edge, smaller to fit, none on a key without room); for #607 `BrushedFace` (brushed metal streaks on the face, each key its own part of one cached tile) and `CompassRose` (a compass star behind the legend, lit on one half of each point); for #609 `Dust` (settled sand: a haze rising from the bottom of the face, thin where the legend stands, with grains); `KeyEffects.legendGlow` (neon legends, or a drop shadow) |
| Round keys | `KeyShape.TYPEWRITER`, `ANTIQUE` | their own rim, wall and glass dome in the theme's `Metal`; of the cap effects they take only `Halo` (the light on the plate round the key) and `Glint`; a light under them is the deck's `bed` |
| Decorations | `KeyDecor` | `Stripes` (hazard tape: left, ends, bottom band), `Marks` (star, planet, moon, dot, splatter, chevrons, heart, sparkle, plus, swash, rune, tick, wax seal, ring, crack, thin ring; for #612 a baroque scroll and a ruled line with a small diamond; in a corner, splashed at the corners, at the ends, round the label in pairs (outer larger with `FLANK_PAIRS_OUT`), in the middle, in all four corners; on the mockup's chosen keys by `KeySpot`), `Caption` (a small word under the legend, translated), `LightBar` (a glowing strip across the key) |
| Deck | `DeckLook` | a blend with a texture (scanlines, grid, honeycomb, grain, stars, noise, dots, circuit, hearts, heart grid, glitter, brushed, wood, parchment, bubbles; for #613 caustics, silk, sheen, drops and vignette; for #607 burl wood and teak planks with caulked seams; for #609 woven fabric, a scuffed case and moss with pine twigs in the corners), more `layers`, a `glow`, a `frame` (line, chamfer, notched, brackets, wavy, HUD, beaded), which can tint a plate inside it (`fill`) and keep room round the keys (`marginDp`) so it shows, and a `bed` |
| Under the keys | `DeckLook.bed`, `KeyBed` | drawn by the deck where the keys are (`KeyBedDrawable`, redrawn only when they move or change): a blurred light that spills past each key onto the deck and the keys next to it and shows through clear caps, with a hot core; an outer glow from under flat keys; the switch seen through a clear cap; the keys' own halos marked `under` (an empty bed is made for them, with or without a deck): the one way for a glow to spread past a key's cell, drawn before any key so no key paints over another's glow; a short metal `stem` under each key on a round foot, two under a wide key (#613); under a round (`CIRCLE`) key the light follows its circle, not its face's box (#612); webbing `straps` (#609) across the deck between the rows of keys, with stitched bar tacks |
| Strip | `KeyboardTheme.stripText`, `stripDivider`, `DeckLook.stripFrame` | the suggestion text and divider colors, and a frame round the strip alone |
| Font | `SkinFont` | any `LegendFont` (downloaded when picked), weight, italic, capitals |
| Key options (#623) | `SkinKeyOptions`, `KeycapDrawable.drawScaledSkinFace` | the user's key options stay on under a skin, in its own colours. Realistic mechanical keycaps lay the skin's face out as the flat key does and scale the whole of it (picture, texture, rim, gradients, plate, lit edge and outline, a hexagon or a gem's octagon included) onto their smaller top; the corner slider rounds that face as it rounds the flat key's. Glowing spectrum letters give letters and digits the spectrum by their place in the row, as with no skin; so do the symbols on the 123 pages; Enter, the space bar, the page keys and the bottom row's comma and period keep the skin's colours. The hue is made as light (dark letters: as dark) as it takes to read on that key's own face as drawn (`spectrumLegend`, `faceAsDrawn`: a skin may colour letters and digits apart, and a see-through face shows mostly the deck). Each letter glows in its own hue (`spectrumGlow`), as bright as leaves it readable; dark letters on a light face glow in a light tint of the hue, or not at all: never a dark halo. A skin's dark legend shadow gives way to that glow (Smoked amber, Blueprint) or stays as it is where the letters need it (Alien crystal), and is never widened. `SkinGlowTest` draws every skin's letters and digits and measures the ground within 1dp of the strokes: 4.5:1, or nearly what the skin's own letter has on that very key where that is about as little (white on Candy pink and on Alien crystal's light facets, ink on Red brick's dark patches); the corner symbols read as well as the skin's own or at 4.5:1; on Candy pink and Teal jelly the letters are nearly white and the hue is mostly in the glow. Accent Shift and Delete take the skin's Enter (its `ENTER` role, else its theme's accent) when it stands out from its letters by `MIN_ACCENT_DE` (CIE76 ΔE 10): its colours and its cap effects (`capRole`, so a Watch dial's green glass dial, not the letters' navy one), with their own outline, decorations and New Year pictures (a Parchment Shift gets no wax seal). A skin whose Enter is its letters' colour (Laser, Phosphor, Black chrome, Soap bubbles, Smoked amber, the gold and the silver New Year keys) keeps the letters' cap and swaps their two colours, the legend's as the face and the face's as the legend. `SkinKeyOptions.readable` then picks their icon colour against the face as drawn (a see-through face shows mostly the deck; on a typewriter shape it is solid): the palette's legend when it keeps 4.5:1, else the letters' legend, their face, white or black. `SkinOwnKeysTest` draws every skin's accent Shift and Delete, flat, mechanical and on a typewriter shape, and measures the icon's pixels against the face pixels within 1.5dp of its strokes: at least 3:1 (WCAG 1.4.11, non-text contrast: they are icons). A New Year Shift or Delete keeps its star or snowman, its icon on the badge in the badge's colours. The press lights stay as they are |
| New Year (#535) | `KeyEffects.newYear` (`NewYearDecor`), `NewYearArt`, `NewYearKeyPainter`, `NewYearOverlay`, `DeckLook.newYear` | snowflakes and two fir branches on the deck; snow lying on each key's top, kept above its legend (the snowy caps); a picture on the special keys (a star on Shift, a snowman on Delete, a bell on the page switches, a clock at midnight on the emoji key, a gift box on Enter), whose own icon or label becomes a small badge in its corner; over all the keys a garland of glowing lights along every row, hooked on each glass ornament's metal cap. The garland is drawn into one image for where the keys are, again only when they move; the badges follow the key's icon as it is now (Shift's states) |

Plain keyboards draw exactly as before: a key with no look of its own (`CapLook.of` returns null) takes
none of the new paths, and all non-skin screenshots stay the same.

## The 39 mockups and the skin engine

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
| #535 New Year: red and gold, silver and blue, night; glass ornaments or snowy caps | all six: built as six skins (the engine has no per-skin choice, so each colour scheme and key style is its own skin). Silver and blue with snowy caps had no mockup of its own: it takes the silver and blue colours with the snowy caps of the other two | the lights glow but do not twinkle: they are drawn lit and still |
| #613 Eyeshadow palette, Aqua gel, Pearl and caramel, Perfume glass | all: built (powder pans with shell ridges and shimmer in rose-gold rims, frosted gel with water drops on caustic water, pearl domes with a faint rainbow in gold rims on caramel silk, faceted glass blocks of liquid on gold stems; a green glass Enter glowing under the keys in all four; soft shadows under the flat keys from the deck's `bed`) | the strip's ornaments (mirror, brush, blush swipe, leaf, blossom, citrus peel); the space bar's "typegrain" with rules (it shows the language); the Enter's bezel plate; drops that cross a key's edge; frosted blur; Palatino (PT Serif stands in) |
| #612 Quilted leather, Navy baroque, Ivory on emerald, Mother-of-pearl, Watch dial | all: built (black leather pillows stitched round with a quilted space bar on red satin, navy lacquer with gold rims and gold scrolls on navy velvet, ivory keys with gold rims and ruled lines on emerald satin, round mother-of-pearl keys in rose gold with a pavé Enter on pink satin, round sunburst dials with hour marks in knurled steel and a balance wheel by the Enter's legend on brushed steel; a green glass Enter glowing under the keys in all five; serif capitals) | the red and emerald satins' crests are deeper than the mockups' so the strip and panel text keeps 4.5:1 on them; no makers' marks, monograms, chains or crowns (generic crafts only); the balance wheel shows only on an Enter wide enough for it beside its legend; Hebrew letters in the phone's own serif |
| #607 Gunmetal cockpit, Navy and gold, Burl wood, Yacht helm, Space station | all: built (brushed gunmetal keys with green function legends, a HUD strip frame and a status light on Shift; black gloss keys in gold rims on navy; navy keys in gold rims on burl wood; navy keys in chrome rims on teak planks with a compass rose on the Enter; white panel keys and brushed steel function keys with green status lights and screws on the space bar, on brushed steel; a green glass Enter glowing under the keys in all five; ruled lines on the space bar) | the bands below the keys (the fighter's hazard stripe, the station's green light dashes) and the station's dark grooves between rows; the strip's ornaments (bezel screws, a gold rule with a diamond, the yacht's stitched cream leather); the status lights' glow; worn, chipped edges (a rim and bevel stand in); the serif mockups' old-style digits (PT Serif has lining ones); no makers' marks, insignia, flags or markings (generic cockpits only) |
| #609 Moss case, Plate carrier, Night rain, Desert case | all: built (wet black sculpted keys on an olive scuffed case with moss and pine twigs in its corners; black keys on woven olive fabric with webbing straps and bar tacks between the rows; wet black keys with rain drops on a black case with a green glow spilling from the Enter; black keys with settled sand on a sand-coloured case; one glowing green Enter in all four; bold sans capitals) | the strip's ornaments (buckles, latches, screws, rain streaks, a stitched seam, the night strip's glow); moss over the keys' corners and in the strip (it stays on the deck, behind the keys); the case's rim and lip groove and the night case's ribs; the drops' green tint near the Enter; dust along the keys' edges (a smooth haze stands in); the space bar's "typegrain" (it shows the language); no camouflage, insignia, patches, flags, weapons, logos or brands (generic gear only) |
| #611 Black crystal (rose gold, gold, silver), Clear diamond (platinum) | all: built (black step-cut crystals in rose-gold, gold or silver settings, clear diamonds with a faint pastel fire in platinum, each stone's facets its own; four claws, a sparkle now and then; a green emerald-cut Enter glowing under the keys in all four; serif capitals on the stone's table; dark boards lit faintly from the top right) | the corner hints lie on a small plate in the stone (the facets under them run from near black to light); a label wider than the table ("123") runs onto the facets; generic gems only, no maker's cut, mark or setting; Hebrew letters in the phone's own serif |
| #535 New Year: red and gold, silver and blue, night; glass ornaments or snowy caps | all six: built as six skins (the engine has no per-skin choice, so each colour scheme and key style is its own skin). Silver and blue with snowy caps had no mockup of its own: it takes the silver and blue colours with the snowy caps of the other two | the lights glow but do not twinkle: they are drawn lit and still |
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
| condensed technical sans (Hazard lab, HUD, Gunmetal cockpit) | Oswald (downloaded) |
| plain bold sans (Space mission, Industrial, Space station, the #609 field skins) | Sans |
| plain monospace (Blueprint) | Mono (on the phone, nothing to download) |
| bold typewriter monospace (Typewriter) | Cousine |
| book serif (Walnut and brass; Palatino in Eyeshadow palette, Pearl and caramel, Perfume glass; the #612 skins' serif capitals; Navy and gold, Burl wood, Yacht helm) | PT Serif |
| old-style book serif (Parchment, Carved stone) | EB Garamond (downloaded) |
| calligraphic script (Calligraphy) | Marck Script (downloaded) |
| soft rounded sans (Bubbles, Candy, New Year) | Nunito |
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
8. Give the skin its sound (#529): an entry in `SoundChoice.SKIN_PACKS`, the pack it brings with the
   default "Sound: Follow the skin". `SoundChoiceTest` fails for a skin without one.

## Skin sounds (#529)

With Settings > Sound & vibration > Sound on **Follow the skin** (the default), the skin worn brings its
sound pack; the user can also pick any pack for every skin. A skin counts as worn while its theme is on.
With no skin worn, Follow the skin plays nothing, as the keyboard did by default before.

A pack is a manifest (`manifest.json`: key kinds to takes, a gain per kind and per pack, the pitch and
loudness spread) beside short 16-bit mono WAV files; see `sound/SoundPack.kt`. The kinds are letter,
space, delete, enter, function, release (key-up) and snap (the entrance animation); Space, Delete, Enter
and the function keys play the letter sound when a pack has none of their own. Each press plays one take,
never the same one twice in a row, a little higher or lower and louder or softer.

A "say the letter" pack also has an optional `letters` map (a letter, any case, to its own file): a letter
key whose letter is there plays that file; every other key plays the pack's letter sound. Manifests without
it read and write as before.

Three more optional keys came with the user's own sounds (#542): `name` (the pack's name as the user typed
it, at most 40 characters), `in_turn` (true: the takes play in turn rather than at random) and, per kind,
`pitch` (the kind's own playback rate, 0.5 to 2). The user's packs (`UserPacks`,
files/my_sounds/mine_<n>/, out of Android backup) use all three: their letters play in turn, and the
function keys play the letter takes at `pitch` 0.9. Like `letters`, each optional key is written only when
not the default, so the built-in manifests are unchanged.

The built-in packs (`SoundProfile`, listed in the settings under Mechanical, Materials, Fun and Voices):

- **Synthesized** (`SoundSynth`, `MechanicalSounds`, `TypewriterSounds`, `MaterialSounds`, `FunSounds`):
  the eight profiles of #20 and, from #529, Stone, Gold, Steel, Playing cards, Mahjong tiles, Pixel, Little
  toots, Polite boops and Steam typewriter. They are rendered from code into the app's cache at first use
  (`BuiltInPacks`), so they add nothing to the APK. A new profile goes at the end of the enum: the
  synthesis seeds each take with the profile's ordinal.
- **Recorded** by the owner (#529): Real keyboard, Real toots, Piggy, Cough, Alien voice, Say the letter
  (English and Russian) and Rude jokes. They ship in `app/src/main/assets/sound_packs/<id>/` (Rude jokes: `app/src/full/assets/sound_packs/humor/`, #695) in the pack
  format (16-bit mono WAV at 48 kHz) and are copied into the cache at first use.
  `tools/import_sound_pack.py` makes such a folder from a folder of cut takes.
- **Rude jokes** has swear words: it is marked 18+ in the list, is never a skin's pack (`SoundChoice.forSkin`
  refuses an adult pack) and plays only when the user picks it. It is not in the Google Play build (#695):
  its files are in `app/src/full/assets`, which only the debug and release builds compile, and
  `SoundProfile.offered` leaves it out of the list there. A stored choice of it follows the skin there and is kept
  for a build that has it. `tools/check_play_build.py` fails a Play APK or bundle that holds an adult pack.

Phone click stays the phone's own sound. Until the skins' own packs are made, each skin has the closest
built-in one:

| Skins | Pack |
|---|---|
| Space mission, Pink crystal, Night rain | Linear |
| Hazard lab, Phosphor terminal, Gunmetal cockpit | Clicky |
| Industrial, Alien glyphs, Moss case | Thock |
| Sculpted rows, Smoked glass, Plate carrier | Tactile |
| Mint and chrome, Walnut and brass, Black chrome | Typewriter |
| Pastel and Soap bubbles, the sweet skins, Hologram HUD, Teal jelly, Bio-membrane, Aqua gel | Bubble pop |
| Laser | Pixel |
| Honeycomb light and dark, Crystal shards | Wooden block |
| Carved stone, Pearl and caramel, Mother-of-pearl, Black crystal in rose gold, Red brick, Jerusalem stone, Megalith (#516) | Stone |
| Perfume glass, Navy baroque, Red and gold baubles, Night baubles (#535), Black crystal in gold, Forged copper, Verdigris, Bronze, Brass (#516) | Gold |
| Ivory on emerald | Mahjong tiles |
| Silver and blue baubles (#535), Watch dial, Black crystal in silver, Forged steel (#516) | Steel |
| Blueprint, Calligraphy, Parchment, Eyeshadow palette, Quilted leather, the three snowy New Year skins (#535) | Soft tap |
| Piggy (#528, still to come) | Piggy |
| Paws and backsides (#528, still to come) | Real toots |
