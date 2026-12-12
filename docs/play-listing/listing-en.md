# Store listing text: English (en-US)

> **Draft for review (#63).** Copy each block into Play Console > Grow users > Store presence > Main store listing. Limits: name 30, short description 80, full description 4000 characters.

Every claim is backed by the app as it is on `master`: the README, `changes/`, the Settings pages and the [data inventory](../legal/data-inventory.md). Two lines depend on the Play build. See [Lines that depend on the build](#lines-that-depend-on-the-build).

## App name (18 / 30)

```text
Typegrain Keyboard
```

## Short description (70 / 80)

```text
A keyboard that corrects and learns on your phone. No account, no ads.
```

## Full description (3,923 / 4,000)

```text
Typegrain is a keyboard for Android that corrects your typing and learns how you type, right on your phone. It is built for typing in any language. English, Russian and Hebrew are the first to have their own keys, dictionaries and autocorrect, and more languages are planned.

Typing
• Autocorrect with four levels: Off, Gentle, Normal and Strong. It looks at the words around a typo, puts back missing hyphens and writes known abbreviations the usual way.
• Press Delete right after a correction to get your word back. The keyboard then leaves it alone.
• Suggestions above the keys, including whole phrases and an emoji for the word you type.
• Swipe the space bar to change the language. Hold it and slide to move the cursor.
• Slide left on Delete to delete whole words. Shift + Delete deletes forward.
• The keyboard opens in the language you last used in each app.
• Number, phone and date fields get a digit pad. Password, e-mail and web address fields are never corrected.

Learning on your phone
• Typegrain learns your words, your usual typos and where your finger lands on each key.
• The Learned words page shows every learned word and where it came from. Edit, keep or delete a word, or add your own.
• Nothing is learned in password or private fields, or while Incognito is on.

Tools above the keys
• Clipboard history: tap to paste, and pin what you want to keep. Unpinned copies are deleted after an hour unless you choose otherwise. Copies marked as sensitive, such as passwords from a password manager, are never kept.
• Translate runs on the phone with Google ML Kit language packs for dozens of languages, downloaded only when you ask. For fun, it also writes Morse code, Braille, runes, upside-down text and ASCII-art banners.
• Fix & style, Fix errors and Punctuation fix spelling and punctuation, or rewrite a text in another tone, such as formal or casual. They run on an optional AI model that works on the phone. You download it once in Settings; the default model is about 5 GB.
• Draw me turns a word into a picture made of characters, with the same AI model. Picture to art turns a photo into text art.
• An emoji panel with categories, recent emoji and skin tones; an Edit text panel with arrows, select, copy, paste, undo and redo; and a one-handed mode.

Your look
• More than 80 themes in 14 collections, plus Material You colors from your wallpaper, in light, dark and AMOLED modes.
• Backgrounds behind the keys: wood, metal, leather, moods or your own photo.
• Mechanical keycaps in 17 shapes, keyboard cases, 25 fonts for the letters, and sliders for key height, width, rounding and spacing.
• Backlight, 14 lighting effects, reflections between keys and a color for the pressed key.
• Key sounds, and vibration you can tune, with its own strength for the space bar.

Privacy, in plain words
• Typing, autocorrect and learning work without the internet. What you type is not sent to us or to anyone else. The one exception is the corrected-words option below, which you turn on yourself.
• No account, no ads and no analytics of our own.
• What the keyboard learns stays in the app's private storage, is left out of backups, and can be erased with one button.
• The app goes online only for what you start: downloading the AI model, a translation pack or a font, or sending a crash report or a message to the developer. Once you open Translate, Google ML Kit sends Google technical usage data, never your text.
• Anonymous typing statistics, which help improve autocorrect, are off until you turn them on. They hold no words unless you also choose to send corrected common words.
• When you turn on any keyboard, Android warns that it can collect what you type. Typegrain's privacy policy lists everything the app keeps and sends.

Source code
The app is free. Its source code is published on GitHub under the PolyForm Noncommercial License, so anyone can check what the keyboard does.
```

## Lines that depend on the build

- **"Anonymous typing statistics ..."** The two Typing logs switches exist only in a build made with a crash relay address (`RelayLogs.available`). The release build has one (`release.yml` passes `tools/crash-relay-url.txt`). If the Play build has none, delete this bullet, and the "one exception" sentence of the first privacy bullet with it.
- **"sending a crash report or a message to the developer"** is true in both kinds of build. With the relay, the message goes to the developer privately; without it, the app opens GitHub in the browser.
- **Nothing here mentions Debug mode, test builds or updates from GitHub.** The text assumes the Play build of #180, without them. If Debug mode stays, the privacy bullets must say what it records and sends, and the listing must match the rewritten privacy policy.

## Words avoided

Per Play's metadata policy: no "best", "#1", "top", "new" or "free" in the name, no other keyboards' names or comparisons, no calls to action, no emoji, and no keyword lists. "Free" appears once, as a plain fact in the last paragraph.
