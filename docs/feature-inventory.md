# Keyboard feature inventory: Bram's Keyboard vs Microsoft SwiftKey vs SmartAIKeyboard

Collected 2026-12-08 on an Android 16 emulator (1080x2400) by walking every settings screen of both apps.
Section 3 and the "Ours" column were last updated for master d351eb3 (after PRs #15-#19). What is planned
lives in the [issues and milestones](https://github.com/TypeGrain-SW/SmartAIKeyboard/milestones).
Versions: Bram's Keyboard 1.5.29 (`com.adrienmaciel.bramskeyboard`), Microsoft SwiftKey AI Keyboard
9.13.21.4 (`com.touchtype.swiftkey`, installed from Play for this survey, no sign-in).
Reference only: we implement our own versions, no assets copied.

Legend: **default** = state seen on a fresh install. "Premium" = needs Brams Points (BP) / Brams Pass purchase
or Microsoft account sign-in. Toggle defaults read from `checked` state in the UI dump.

Caveats: SwiftKey's account-only areas (Copilot chat, AI stickers/creations, Rewards, cloud sync/backup) were
not entered (no sign-in by rule). SwiftKey keypress-sound profile list was greyed out (sound is off by default),
so its options are not enumerated. IME panels are custom-drawn, so panel contents come from screenshots.

---

## 1. Bram's Keyboard 1.5.29 (settings app, Compose, search box at top)

Top of main screen: a two-step setup card, **Account** (sign in to keep BP and buy),
a dismissable tip card, **Search settings** box.

### 1.1 KEYBOARD APPEARANCE
- **Keycaps** (summary "Blue · XDA")
  - Live keyboard preview at top.
  - Signature themes shortcut (5 of 214 owned, BP balance).
  - COLOR THEME: chips Brams / **Blue** (default) / Green / Yellow / ... ; **Material You** (follows system color).
  - Light or dark: **System** (default) / Light / Dark / AMOLED. Applies to keyboard + app.
  - Color follows the app (toggle, off): accent takes the main color of the app being typed in.
  - BRAMS BLUEPRINT THEMES: per-key color designer (key color, keycaps, sound, lights) - "coming soon".
  - KEY SHAPE (single choice, 16+): Cylindrical, SA, DSA, **XDA** (default), Pill, Gloss, MT3, OEM, KAT, Studio,
    Sculpted, Round, Low profile, Chiclet, Spherical, Flat, Retro.
  - Uppercase legends (off): capital letters on keys, text stays lowercase.
  - Blank keys (off): hide letters/numbers/symbols; function keys keep icons.
  - Entrance animation (off): on open, keyboard rises with bare switches, keycaps snap in with sound.
  - LEGENDS AND TOUCH: Letter size slider (100%, ticks ~70-150%); Key preview (off in Bram's default);
    Show symbols on keys (off) - long-press symbol in corner; Key spring slider (70%) - release speed.
- **Lights and effects** (summary "Backlight 15% · Spectrum cycle")
  - BACKLIGHT: Brightness slider (15%) - legend glow/whiteness like a backlit keyboard.
  - Function key paint slider (100%) - strength of Shift/Delete/Enter/page-key legends.
  - RGB effects (single choice): Normal, Static, Breathing, Wave, Waterfall, **Spectrum cycle**, Reactive,
    Ripple, Starlight, Spiral, Rain, Visor, Fire. Speed slider (50%).
  - REFLECTIONS AND TOUCH COLOR: Reflections (off) - colored keys cast color on neighbors;
    Color the pressed key (off) - pressed key lights in chosen color (color picker).
- **Size and spacing** (summary "Height 100% · space below 0 dp")
  - Keyboard height slider (100%).
  - Suggestion size: **Default** / Large / Larger / Largest.
  - Space below keyboard slider (0 dp).
  - Space between keys slider (2 dp); Space between rows slider.
  - Rounded top corners: slider/choice (Square default).
  - GRABBER: Grabber (on) - drag grille on toolbar to resize; Responsive keys (on) - dragging changes key
    height (space-below set to 30 dp) vs. only space below.
- **Sound and vibration** (summary "Mechanical · volume 15%")
  - SOUND: Key sounds (on); Switch type (16 profiles): **Mechanical**, Deep, Pebble, Snip, Classic, Springy,
    Fast, Cushioned, Mac, Low profile, Aluminum, Magnetic, Medium, Silent, ...; Volume slider (15%);
    Mute in silent mode (on).
  - VIBRATION: Strength slider (75%); Tap style (Firm, other styles); Space bar strength slider (100%, own
    fuller buzz, 0% = off for space only); Vibrate when moving cursor and deleting (off).
- **Signature themes** (5 of 214 owned) - PREMIUM (BP / Brams Pass)
  - YOUR POINTS (BP balance, 1 BP per key typed), Brams Pass (all themes/keycaps/stickers), Buy BP.
  - Search themes; Mine (5 themes); COLLECTIONS: Multicolor (12), Pride (9, new), Supimpa (24), Gradient (21),
    Monocolor (30), Pocket Classics (22), Morph (28, "raised" light-and-shadow keys), ...
- **Stickers** (space-bar sticker, "Brazil") - mostly PREMIUM
  - Make your own (FREE): Emoji (up to 3) or Text (up to 16 letters) sticker on the space bar; 4 newest kept.
  - Mine (53), collections: Christmas ornaments, Halloween, Pride, Graphics card, SpiderType, Flags (33/33, in use), Nerd...
- **Custom keycaps** ("All original") - mostly PREMIUM
  - Where it goes: Shift / ?123 / Enter / Backspace; pick an artisan keycap design per key; some animate and
    react to typing (disabled in password fields). Collections like stickers.

### 1.2 TYPING
- **Typing** (summary "Auto caps")
  - WHILE TYPING: Swipe to type (off); Voice typing (off) - mic button on toolbar, on-device;
    Auto capitalization (on); Shift + Delete deletes forward (on); Double-space period (on);
    **Long-press shortcuts** (On · 6 of 6) -> sub-screen: Use shortcuts (on, hold letter and slide to icon),
    Show hint on keys (off), shortcuts A=Select all, C=Copy, X=Cut, V=Paste, Z=Undo, Y=Redo.
  - SYMBOLS: Currency key - Automatic (follows first language) / $ € £ ¥ ₹ R$ ₽ ₺ ₩ ₴ ₦ ...
  - POSITION: One-handed mode Off / Left / Right; Floating when the phone is sideways (toggle; remembers spot).
- **Autocorrect** (summary "Moderate · suggestions, emoji")
  - AUTOCORRECT level: Off (only suggests) / **Moderate** (replaces when sure) / Aggressive.
  - Adaptive touch area (on) - edge taps go to the neighbor letter if only it continues the word.
  - SUGGESTIONS: Suggestion bar (on); Emoji (on) - emoji suggestion for words and `:code`; Space after a
    suggestion (on).
  - LEARNING: Learn new words (on); Remember typed emails (on).
  - My email and phone: up to 3 emails, 2 phones, shown first in email/phone fields (never in passwords/incognito).
  - Learned words and shortcuts (link); Delete learned words.
- **Layout and keys** (summary "QWERTY")
  - KEYBOARD LAYOUT: **QWERTY** / AZERTY / QWERTZ / Portugues (ABNT) (+ Colemak/Dvorak-like further right).
  - SPLIT KEYBOARD: **Automatic** / Always / Never; Split on phones in landscape (off); Repeat middle keys
    (off); Gap width slider (18%).
  - KEYS: Number row (off); Numbers on the top keys (on, corner hint); Taller symbols keyboard (off, extra
    currency row on ?123); Comma key (on); Period key (on); Space after comma (on); Space after period (off);
    Long press in order of use (on, most-used accent first); Touch and hold time slider (300 ms).
- **Languages** (English (US) ON)
  - Search; ~120 downloadable languages (0.1-20 MB each) grouped LATIN ALPHABET / OTHER SCRIPTS incl.
    Russian, Ukrainian, Hebrew, Arabic, CJK, Indic. Typing in all active languages without switching.
    Language list version; Check for language updates.
- **Translation** - on-device offline translation, ~30-76 MB per language pack (English = bridge), list of
  ~60 languages incl. Hebrew; "Space used by translation".
- **Emojis** (summary "Medium · ✋")
  - Emoji size: Small / **Medium** / Large.
  - Skin tone: 6 tones (default yellow).
  - Emoji key (toggle) next to space bar; KEY NEXT TO THE SPACE BAR: **Emoji** / Language.
  - When you hold the emoji key: **Recent** / Pinned; PINNED EMOJIS: 5 editable slots.
- **Toolbar** ("5 of 6 tools")
  - Pick up to 6 tools, drag to reorder. Defaults ON: Emoji, Clipboard, Settings, Translate (+1).
    Available: Themes, Quick settings, Kaomoji, Number pad, Calculator, Quick notes, Styled text, Tidy up text,
    Editing, One-handed mode, Incognito mode, Switch keyboard language, Switch keyboard.
  - Group the tools (on) - single grid icon opens all tools; Hide the toolbar (off); System buttons below
    (off); Switch keyboard button (on, Android 16+); Brams Points on the toolbar (off); Character counter (off,
    shows N/LIMIT when field has max length).
- **Words and shortcuts** - Text shortcuts (shortcut -> text, "Replace on its own" toggle off); Learned words
  list (add/remove); Not suggested (blocklist); Remembered emails.
- **Clipboard** - Clipboard time: 15 min / 30 min / **1 hour** / 3 h / 6 h (pinned never expire).
- **Brams Wiki** (external link).

### 1.3 YOU
- **Statistics** - Weekly summary notification (off); Tips and news (on/off); Count statistics (on);
  words/keys/speed/busiest keys charts (counts only).
- **App appearance** - **Light** / Dark / AMOLED (settings app only).
- **Privacy** - Incognito mode (off); privacy statements; Read policy; AUTOMATIC BACKUP: Save a copy on its own,
  Frequency Daily/Weekly, Folder picker, Back up now; BACKUP AND RESTORE: Create backup (optional password),
  Restore backup.
- **Feedback**, **Restore defaults** (dialog: everything except languages and words), **About Brams**.
- Home-screen widget: summary widget (stats).

### 1.4 Bram's in-keyboard UI (text field)
- Toolbar row: grabber grille (drag to resize), Tools grid (grouped), Switch-keyboard, Hide-keyboard chevron.
- Tools panel: Translate, Emoji, Clipboard, Themes, Quick settings, Kaomoji, Number pad, Calculator, Quick notes,
  Styled text, Tidy up text, Editing, One-handed mode, Incognito mode, Switch keyboard, Settings, "Edit toolbar".
- Emoji panel: search box, skin-tone button, categories (recent, smileys, animals, food, travel, activities,
  objects, symbols, flags, kaomoji tab with Happy/Love/Sad/Angry/Surprise/Shy), ABC + backspace.
- Clipboard panel: history (text + images), pin to keep.
- Quick settings panel: tiles Sound, Vibration (level), Autocorrect (level), One hand, Floating, Numbers,
  RGB effect, Incognito; Volume and Height sliders.
- Translate panel: source/target language pickers with swap, translated preview, Type mode.
- Styled text panel: Bold / Italic / Cursive ... (Unicode math letters) of current text.
- Tidy up text: proposes fixes (capital letter, final period ...) with Keep / Apply.
- Editing panel: arrow keys (← ↑ → ↓, line start/end), Select, All, Copy, Cut, Paste, Undo, Redo, Backspace, Enter.
- Space bar: flag sticker + language label; long-press space trackpad cursor.

---

## 2. Microsoft SwiftKey AI Keyboard 9.13.21.4 (settings app)

- **Account** - Sign in (Microsoft/Google) for backup & sync, Copilot. (not entered)
- **Microsoft Rewards** - points promo ("Switch to Bing"). (not entered)
- **Languages**
  - Installed list (English (US), Layout: QWERTY). Tap -> layout chooser: QWERTY, AZERTY, Colemak, Dvorak,
    QWERTZ, QZERTY (+ more per language), "Try now".
  - Add languages: ~700 languages, search; Multilingual: type in up to 5 installed languages simultaneously;
    swipe spacebar left/right to change layout.
- **Themes** - filter chips (All, Sports, Festive, Floral, Celestial, ...); Yours: **Fluent Adaptive** (default),
  High Contrast, High Contrast Minimal; gallery of downloadable themes (country flags, Scenic, Feather...);
  **Create**: custom theme = background photo (crop, brightness), Key borders toggle (on), symbols/labels.
- **Typing**
  - Autocorrect (on) - correct to middle prediction.
  - Undo autocorrect on backspace (off).
  - Quick prediction insert (off) - space inserts middle prediction.
  - Quick period (on) - double space.
  - Auto capitalize (on).
  - Auto space (on) - spaces with punctuation.
  - Cursor control (on) - hold space to move cursor.
  - Quick delete (on) - slide from delete to select and delete text.
  - Gesture input: **Flow** (swipe typing) / Gestures (swipe left = delete word, swipe down = hide).
  - Show predictions after Flow (off).
  - Physical keyboard sub-screen: Autocorrect (on), Quick prediction insert (off), Auto capitalize (on),
    Punctuation completion (on), Auto space (on), Shortcut keys, Auto show/hide virtual keyboard (on),
    Android settings link, Support.
  - System Grammar corrections (on) - underline grammar mistakes.
  - System Grammar suggestions (on) - in prediction bar.
  - Clear typing data.
- **Emoji**
  - Emoji predictions (on); Dedicated emoji key (on); Emoji access on enter key (off - in chat apps enter
    becomes emoji key unless on); Emoji font: Google Default Emoji / **Latest Google Emoji**.
- **Rich input**
  - Clipboard sub-screen: Remember copied items (on); Remember screenshots (off, needs image access);
    Single column view (off); Sync clipboard history with Windows (account); Show last copied item as quick
    paste in prediction bar (on); Add a new clip (manual); Search clips; pin items (unpinned expire after 1 h);
    slide to delete.
  - Voice typing key (on); Multi-modal voice typing (on) - dictate and type at once.
  - Microsoft Copilot Search (on) - search recommendations; Compact mode (off) - fewer suggestions, smaller bar;
    Copilot Search history (on); Clear search history.
- **Layout & keys**
  - Resize (drag handles for height/width).
  - Number row (off).
  - Number position in number & symbols layout: **Top (Number row)** / Left (Number pad) / Right (Number pad).
  - Long-press symbols (off) - always show hints.
  - Accented characters (off) - long-press shows all accents.
  - Arrow keys (off) - arrow row on keyboard.
  - Key pop-ups (on).
  - Large key text (on).
  - Long-press duration slider (450 ms).
- **Sound & vibration**
  - Keypress sound volume (toggle off, slider 2); Keypress sound profile (Modern; disabled while sound off);
  - Use the Android default vibration (on); Keypress vibration (toggle off, slider 10 ms).
- **Privacy** - Microsoft privacy policy, data sharing info, Klipy GIF privacy policy.
- **Achievements** - typing stats (keystrokes saved, typos corrected, words flowed, heatmap) (badges).
- **Help & Feedback**, **About Microsoft SwiftKey**.

### 2.1 SwiftKey in-keyboard UI
- Toolbar row: Copilot (AI chat / rewrite / tone, needs sign-in), AI stickers ("Create"), Clipboard, Translator
  (Microsoft Translator, online), Voice (mic), Search (Bing/Copilot), "..." menu.
- "..." menu (reorderable "Reorder items"): Sign in, Rewards, GIF, Tips & new, Stickers, Settings, Languages,
  Layouts, Incognito, Resize, Themes, Modes, Emoji, Share (app), Autocorrect (quick toggle), Create (AI image).
- Modes: **Full** / One-Hand / Float / Thumb (split), + Resize.
- Emoji hub tabs: Emoji, GIF (Klipy), Stickers, AI image creation, "AI creations"; emoji search; "fast emoji from
  what you just typed" (emoji predictions from text); categories + recent; skin tones via long press.
- Prediction bar: 3 predictions (middle = autocorrect), collapse chevron; long-press prediction to remove word.
- Bottom row: 123, emoji, comma (long-press mic), space (swipe to change language), punctuation key ".,!?"
  (long-press list), enter; globe/hide in nav bar row.

---

## 3. SmartAIKeyboard (ours) - current state (from code)

Keys & look → Skins includes eight stone and metal finishes (#516). Red brick, Jerusalem stone,
megalith, forged steel, forged copper, verdigris, bronze and brass use procedural textures.
The skin changes key appearance while keeping the layout, touch targets and letter size.

Settings (`settings/`): a home page with Enable / Switch keyboard buttons and a test field, then pages
(Themes, Keys & look, Lights, Vibration, Typing, Autocorrect & suggestions, Dictionary & learning, Debug, About),
the look and feel pages with the live keyboard pinned below; Theme catalog (swatches, incl. DynamicTheme / Material-like);
Key shape (KeyShape incl. Cylindrical, SA, DSA, XDA, Pill, Gloss, MT3, OEM, KAT, Retro, Round, Low profile,
Studio ...); Accents (Shift/Delete accent color, Glowing spectrum letters); Lights and effects (LightEffect list
like Starlight, Spiral, Rain, Visor, Fire ... + brightness 10-100%, default 80); Size and feel (key height
70-140%, letter size 70-150%, key spring 0-100, gap 0-10 dp); Typing (auto caps, double-space period, hold space
to move cursor - all on); Legends (symbols in corner, capital letters on keys, enlarged letter preview).
IME (`ime/LlmKeyboardService.kt` + engine): RU/EN/HE autocorrect with undo-on-backspace and learn-on-undo,
accidental-space merge, suggestion strip, number row in layout, language swipe on space bar with bubble,
long-press accent grid (fixed 300 ms), toolbar (emoji / settings / hide), emoji panel with recents and skin
tones, vibration strength + release tick, autocorrect levels Off/Gentle/Normal/Strong, saved-words manager with
forget-all, learning from final edits and touch points, no learning in password or no-personalized-learning
fields, password/email/URL fields typed verbatim, opt-in Debug mode (logs + dev-build updates).
- Key sounds (#20, #529): Sound & vibration > Sound is "Follow the skin" (each skin brings its sound pack) or any pack, grouped as Mechanical, Materials, Fun and Voices: 17 made in code (Clicky, Tactile, Linear, Thock, Typewriter, Steam typewriter, Soft tap, Wooden block, Stone, Gold, Steel, Playing cards, Mahjong tiles, Bubble pop, Pixel, Little toots, Polite boops), 7 recorded by the owner (Real keyboard, Real toots, Piggy, Cough, Alien voice, Say the letter in English and Russian, Rude jokes marked 18+ and never a skin's, left out of the Google Play build, #695), the user's own packs (My sounds, below), the phone's click, or None; volume and mute when the phone is silent. A pack is a manifest plus short WAV files (docs/skins.md).
- My sounds (#542): the user's own key sounds, recorded in one take on Sound & vibration > My sounds (microphone asked for only at Record; its start click and the tap on Stop are left out, #665; near-silence gives no sounds, #683) or picked from a sound file or a video (its first sound track only, #701), whose part is chosen first (#702: `SoundPartPage`, two edges, places cut out, undo, up to 60 s anywhere in the file; `TrackReader` reads any part to the sample, `Outline` draws a long file without keeping it; a recording is cut at once, its part can be chosen after); cleaned (high-pass, spectral noise gate), cut at the pauses (or evenly when there is none), faded and levelled; each sound played and put on Letters, Space, Enter or Delete, then saved as a pack that letters play in turn and function keys play lower. Rename, edit, delete; only the cut sounds are kept, out of backup. Each new message is brought into view above the keyboard and read by TalkBack (#691).
- My sounds (#542): the user's own key sounds, recorded in one take on Sound & vibration > My sounds (microphone asked for only at Record; its start click and the tap on Stop are left out, #665; near-silence gives no sounds, #683) or picked from a sound file or a video (its first sound track only, #701), whose part is chosen first (#702: `SoundPartPage`, two edges, places cut out, undo, up to 60 s anywhere in the file; `TrackReader` reads any part to the sample, `Outline` draws a long file without keeping it; a recording is cut at once, its part can be chosen after); cleaned (high-pass, spectral noise gate), cut at the pauses (or evenly when there is none, or by hand), faded and levelled; the sounds are bands on the waveform (#702: `SoundCutPage`, `BandsView`), each played, moved, split, joined, removed or added, and put on Letters, Space, Enter or Delete, told apart by a sign as well as a color (`GroupLook`), then saved as a pack that letters play in turn and function keys play lower. Rename, edit, delete; only the cut sounds are kept, out of backup. Each new message is brought into view above the keyboard and read by TalkBack (#691).
- ASCII-art banners (#217, part 1): the Translate panel's To menu has six exact encoders, ASCII art: Standard, Small, Big, Slant, Block and Shadow. They draw the typed text in big FIGlet letters with our own FIGfont reader (kerning and smushing), offline. A banner is at most 30 columns wide, so long text wraps at spaces into several banners. Russian is drawn in Latin letters. A word the font cannot draw (Hebrew, emoji) stays as plain text on its own line. The fonts come unchanged from FIGlet 2.2.5 (BSD-3-Clause) and are credited on the About page. banner.flf is left out because its license is unclear.
- Clipboard (#22, #513) keeps text and pictures for 15 minutes, 1 hour or 6 hours. Pinned items stay until removed. Tap a preview to paste or hold to open Clipboard. If an editor declines a picture, copy it back for the app's Paste command. Pictures stay out of backups.
- Steampunk typewriter skins (#522, phase 1): Walnut typewriter, Black lacquer and gold, and Rose copper and leather in the skin gallery. Every key is a round typewriter cap: a metal ring (brass, chrome or rose copper) round a paper or glass top on a short stem. 123, the space bar and Enter are plates with the same ring and top. The space bar shows the language name and swipe arrows, as on every skin. Six more steampunk skins come in later phases.
- The newest copy above the keys (#706) is on by default. In Typing > Clipboard, hide it after **1**, 2, 3 or 5 pastes or ignore pastes. The time limit is 30 seconds, **1 minute**, 5 minutes, 15 minutes or 1 hour from first display. The first limit reached hides only the preview. Pastes from the bar and its card count. Paste commands in other apps are invisible to the keyboard.
- Report a bad AI result (#676): **Report** at the end of the status line in Fix & style, Translate and Draw me (both only for what the AI model made), and "Report this result" in the held Undo's menu after a one-tap fix, until an Undo. It opens the feedback form (#278) with the tool's name; the user picks offensive, wrong or other, may add a comment, and may switch on the result's text (off by default, shown exactly; not offered for incognito and private fields; in password fields the AI tools are off). Without the relay it asks what is wrong and opens GitHub's bug form with the tool and the reason, never the text; the release workflow refuses to publish such a build.
- Lens mode for low vision (#401): the Lens tool (a switch, pinnable) turns it on and off (`TypingPrefs.lensMode`). A touch on the keys puts the key under the finger in focus, following it one to one, shown twice its size in a lens above the finger (beside it on the top rows); lifting types it as a tap. A hold on a key (its own time since #682, `KeyboardStyle.lensHoldMs`: 1 s, 0.5 to 3 s, not the ordinary long press) opens its extra characters, picked the same way; lifting away from them or off the keys cancels. No gestures meanwhile; the emoji key stays. Keys & look > Size sets the lens's offset above the finger, "Hold time in lens mode" and "Speak the key in focus" (text to speech in the keyboard's language, never in password fields, `ime/LensSpeech`). Under TalkBack's explore by touch the keys work as usual. Code in `ui/lens/` (geometry, session rules, drawables, controller); the touches reach it through `GapFrame.interceptTouch`.
- Toolbar buttons (#24): Settings > Typing > Toolbar buttons lists every tool of the tools panel, each with a switch for the bar and Move up / Move down (also as screen reader actions). It shares the pins with the panel's touch and hold, keeps the bar's limit of 5 and says when the bar is full, and has Reset to default.

Not present: configurable tools, sound, gesture typing, one-handed/float, voice, translation, backup.

Note: the brief said "no auto-caps, no cursor control yet" - the code now has both (`autoCaps`, `spaceCursor`).

---

## 4. Merged feature table

Ours: have / partial / missing. Effort S (<1 day), M (days), L (week+). Value for our users H/M/L.

| # | Feature | Bram's | SwiftKey | Ours | Effort | Value |
|---|---|---|---|---|---|---|
| 1 | Autocorrect on/off + strength (Off/Moderate/Aggressive) | yes (3 levels) | on/off | have (Off/Gentle/Normal/Strong) | - | H |
| 2 | Undo autocorrect on backspace | implicit | toggle | have | - | H |
| 3 | Suggestion strip | toggle + size 4 steps | yes + compact mode | have, hold for full words (#511), no toggle/size | S | M |
| 4 | Space after picked suggestion toggle | yes | auto space | have (#40, Typing > Automatic space) | - | M |
| 5 | Quick prediction insert (space inserts middle prediction) | no | yes | missing | S | L |
| 6 | Auto-capitalization | yes | yes | have | - | H |
| 7 | Double-space period | yes | yes | have | - | H |
| 8 | Auto space after punctuation / after comma / after period | per-key toggles | auto space | have (#40, Typing > Automatic space; period off by default) | - | M |
| 9 | Learn new words + learned-words manager (add/remove/blocklist) | yes | clear data only | partial (saved words + remove, no add/blocklist) | S | H |
| 10 | Text shortcuts / text expansion | yes | no | missing | M | M |
| 11 | Remember emails, "my email/phone" in fields | yes | no | missing | M | M |
| 12 | Emoji suggestions while typing / :code | yes | yes | missing | M | H |
| 13 | Emoji panel (categories, recents, search, skin tone) | yes | yes | partial (no search) | S | H |
| 14 | Emoji size / skin tone default / pinned emojis | yes | font choice | missing | S (after 13) | L |
| 15 | Kaomoji panel | yes | no | missing | S | L |
| 16 | GIF / stickers search (online) | space-bar stickers only | GIF + stickers | missing | L | L |
| 17 | Clipboard history (pin, expiry, images) | yes (15m-6h) | yes (+search, manual clips, quick paste) | have (#22, #513) | M | H |
| 18 | Quick-paste last copied item in strip | no | yes | missing | S (after 17) | H |
| 19 | Toolbar with configurable tools (pick/reorder/group/hide) | yes | yes (reorder) | partial (grouping, pins, Typing > Toolbar buttons to pick and reorder them (#24), optional separate Redo, hold Undo for contextual editing including Case and undoing a fix, #517) | M | H |
| 20 | Editing panel (arrows, select, copy/cut/paste, undo/redo) | yes | arrow-keys toggle | missing | M | M |
| 21 | Long-press letter shortcuts (A/C/X/V/Z/Y) | yes | no | missing | S | M |
| 22 | Cursor control via space bar | yes | yes | have | - | H |
| 23 | Quick delete (slide from backspace selects words) / Shift+Del forward | Shift+Del | slide-delete | have | - | M |
| 24 | Gesture (swipe) typing | yes (off by default) | Flow | missing | L | H |
| 25 | Gestures (swipe left = delete word, down = hide) | no | yes | missing | S | L |
| 26 | Voice typing key (on-device) | yes | yes (+multi-modal) | missing | M | M |
| 27 | Number row toggle | yes | yes | partial (always shown?) | S | M |
| 28 | Number position on ?123 (row / numpad left/right) | numbers on top keys | yes | missing | S | L |
| 29 | Number pad / calculator tools | yes | no | missing | M | L |
| 30 | Long-press symbol hints on keys | yes | yes | have | - | M |
| 31 | Long-press duration setting | 300 ms slider | 450 ms slider | missing (fixed 300) | S | M |
| 32 | Long-press accents in usage order | yes | all accents toggle | missing | S | L |
| 33 | Key preview popup toggle | yes | yes | have | - | M |
| 34 | Currency key choice | yes | no | have (#41, Typing: Automatic by language, or one sign; every sign on its long press) | - | L |
| 35 | Taller symbols keyboard / extra symbol row | yes | no | missing | S | L |
| 36 | Comma / period key toggles | yes | no | have (#119, Typing; both stay on ?123) | - | L |
| 37 | Emoji key next to space / emoji-vs-language key | yes | yes (+on enter) | have (next to 123, not the space bar) | - | M |
| 38 | Layout choice (QWERTY/AZERTY/QWERTZ/Colemak/Dvorak) | 4+ | 6+ per lang | missing (fixed) | M | L |
| 39 | Languages: download manager, many languages | ~120 | ~700 | partial (RU/EN/HE built-in) | L | M |
| 40 | Multilingual typing without switching | yes | up to 5 | partial (swipe switch) | L | H |
| 41 | Language switch by space swipe | via globe/key | yes | have | - | H |
| 42 | Keyboard height | slider + grabber drag | Resize | have (slider) | - | H |
| 43 | Interactive resize grabber on keyboard | yes | yes | missing | M | M |
| 44 | Space below keyboard / bottom padding | yes | no | missing | S | M |
| 45 | Gap between keys / rows | keys + rows | no | partial (keys only) | S | L |
| 46 | Letter size | yes | large key text toggle | have | - | M |
| 47 | Suggestion bar size | 4 steps | compact | missing | S | L |
| 48 | One-handed mode (left/right) | yes | yes | missing | M | M |
| 49 | Floating keyboard | sideways/landscape | Float mode | missing | L | L |
| 50 | Split / thumb keyboard | auto/always/never + gap | Thumb mode | missing | L | L |
| 51 | Themes catalog + light/dark/system/AMOLED | yes | yes | have (catalog) / partial (no system-follow mode toggle) | S | M |
| 52 | Material You / dynamic colors | yes | Fluent Adaptive | have (DynamicTheme) | - | M |
| 53 | Color follows current app | yes | no | missing | M | L |
| 54 | Custom photo-background theme | no | yes (+key borders) | missing | M | M |
| 55 | Per-key designer (Blueprint) | coming soon | no | missing | L | L |
| 56 | Key shapes / keycap profiles | 17 | no | have | - | M |
| 57 | Uppercase legends toggle | yes | no | have | - | L |
| 58 | Blank keys | yes | no | missing | S | L |
| 59 | RGB lighting effects + speed | 13 + speed | no | have (no speed slider) | S | L |
| 60 | Backlight brightness / function-key paint | yes | no | have (#161) | - | L |
| 61 | Reflections / color the pressed key | yes | no | have (#48) | - | L |
| 62 | Key spring (release speed) | yes | no | have | - | L |
| 63 | Entrance animation | yes | no | missing | M | L |
| 64 | Key sounds (profiles, volume, mute in silent) | 16 profiles | profiles + volume | have (#20: 9 profiles; #529: sound packs, Follow the skin; #542: own recorded sounds) | M | M |
| 65 | Vibration strength / style / space bar / cursor ticks | yes | ms slider / system default | partial (strength + release tick) | S | M |
| 66 | Adaptive touch area (neighbour-key correction) | yes | implicit | partial (KeyGeometry in corrector) | M | M |
| 67 | Translation in keyboard | offline packs | online | missing | L | M |
| 68 | Grammar / tidy-up text | Tidy up (caps, period) | grammar corrections | missing | M (LLM) | H |
| 69 | AI rewrite / tone / Copilot chat | no | yes (account) | missing (our core LLM goal) | L | H |
| 70 | Styled text (bold/italic/cursive Unicode) | yes | no | missing | S | L |
| 71 | Quick notes | yes | no | missing | M | L |
| 72 | Quick settings panel in keyboard | yes | Modes/Autocorrect tiles | missing | M | M |
| 73 | Incognito mode (manual + auto in private fields) | yes | yes | partial (auto in private fields, no manual toggle) | S | H |
| 74 | Character counter for maxLength fields | yes | no | missing | S | L |
| 75 | Typing statistics | yes (+weekly notif, widget) | Achievements | missing | M | L |
| 76 | Backup / restore (file, password, auto) | yes | cloud (account) | missing | M | M |
| 77 | Restore defaults | yes | no | have (#61: languages, words, data and privacy choices stay) | - | M |
| 78 | Settings search | yes | no | missing | M | L |
| 79 | Physical keyboard settings / auto-hide | no | yes | missing | M | L |
| 80 | Hide toolbar / switch-keyboard button | yes | globe in nav | partial (settings + hide buttons) | S | M |
| 81 | Space-bar stickers, custom keycaps, points economy | yes (premium) | no | missing | L | L |

---

## 5. Top 30 missing/partial features ranked by value/effort

1. Clipboard history with pin, expiry and pictures (17) — shipped in #22 and #513
2. Quick-paste last copied item in suggestion strip (18) - S/H (after 1)
3. ~~Autocorrect level (1)~~ - done in #16
4. Incognito toggle (manual) + respect IME_FLAG_NO_PERSONALIZED_LEARNING (73) - S/H
5. ~~Emoji panel (13)~~ - done in #15 (search still missing)
6. Emoji suggestions from typed word (12) - M/H
7. Toolbar with configurable tools (19) - M/H
8. Learned-words manager (9) - view/remove done in #16-#18; add/blocklist left
9. Grammar/tidy-up via our LLM (68) - M/H
10. Long-press duration setting (31) - S/M
11. Number row toggle (27) - S/M
12. ~~Emoji key next to space bar (37)~~ - done in #19
13. Vibration strength/space-bar/cursor-tick settings (65) - S/M
14. Long-press letter shortcuts A/C/X/V/Z/Y (21) - S/M
15. Slide-from-backspace quick delete + Shift+Del forward (23) - S/M
16. ~~Auto-space after punctuation toggles (8)~~ - done in #40
17. ~~Space-after-suggestion toggle (4)~~ (done in #40) and suggestion-bar on/off (3) - S/M
18. Space below keyboard padding (44) - S/M
19. Restore defaults (77) - S/M
20. Light/Dark/System/AMOLED mode switch (51) - S/M
21. Editing panel (arrows/select/copy/paste/undo/redo) (20) - M/M
22. Key sounds with a few profiles + volume + mute in silent (64) - M/M
23. Text shortcuts / expansion (10) - M/M
24. Quick settings panel in keyboard (72) - M/M
25. One-handed mode left/right (48) - M/M
26. Voice typing key (Android SpeechRecognizer) (26) - M/M
27. Resize grabber on keyboard (43) - M/M
28. Backup / restore to file (76) - M/M
29. AI rewrite/tone panel (69) - L/H (strategic, our differentiator)
30. Gesture (swipe) typing (24) - L/H

Quick S-wins also worth batching: character counter (74), styled text (70), blank keys (58), kaomoji (15),
RGB speed slider (59). (Comma/period toggles (36) are done: #119; the currency key (34): #41.)
