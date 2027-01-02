# Store listing text: English (en-US)

> Copy each block into Play Console > Grow users > Store presence > Main store listing. Limits: name 30, short description 80, full description 4000 characters.

Every claim is backed by the app as it is on `master` (checked 2026-12-22, `e9bf2238`; languages and voice typing 2027-01-02): the README, `changes/`, the Settings pages and the [data inventory](../legal/data-inventory.md). Two lines depend on the Play build. See [Lines that depend on the build](#lines-that-depend-on-the-build).

## App name (18 / 30)

```text
Typegrain Keyboard
```

## Short description (70 / 80)

```text
A keyboard that corrects and learns on your phone. No account, no ads.
```

## Full description (3,990 / 4,000)

```text
Typegrain is a keyboard for Android that corrects your typing and learns how you type, right on your phone. It types in 40 languages, each with its own dictionary and autocorrect: English, Russian and Hebrew are built in, the others download from Settings. Languages that share letters, like English and Spanish, mix without switching.

Typing
• Autocorrect with four levels, from Off to Strong. It looks at the words around a typo, splits words that ran together, puts back hyphens and capitalizes names.
• Press Delete right after a correction to get your word back. The keyboard then leaves it alone.
• Suggestions above the keys: words, whole phrases and a matching emoji.
• A spelling and punctuation check that only suggests: nothing changes until you tap.
• Swipe the space bar to change the language, hold and slide it to move the cursor, slide on Delete to erase whole words.
• Number fields get a digit pad. Passwords, e-mail and web addresses are never corrected.

Voice typing
• Speak, and the text appears with punctuation. Typegrain's own models for English, Russian, Ukrainian and Hebrew (beta) work on the phone without the internet; download them in Settings.
• Other languages use your phone's own speech recognition.

Learning on your phone
• Typegrain learns your words, your usual typos and where your finger lands on each key. My typing shows which keys you miss.
• The Learned words page shows every learned word and where it came from. Edit, delete or add any.
• Nothing is learned in password or private fields, or while Incognito is on.
• Back up your words and settings to a file you keep.

Tools above the keys
• Clipboard history for texts and pictures: tap to paste, pin what you want to keep. Unpinned copies go after an hour by default. Copies marked as sensitive are never kept.
• Translate runs on the phone with Google ML Kit language packs for dozens of languages; translations are powered by Google Translate (https://cloud.google.com/translate).
• Fix & style, Fix errors and Punctuation correct a text or rewrite it in another tone. They run on an optional AI model on the phone, downloaded once in Settings; the default one is about 5 GB.
• For fun: Morse code, Braille, runes, and text pictures from a word or a photo.
• Emoji, an Edit text panel and a one-handed mode.

Your look and sound
• More than 50 skins for the whole keyboard: stone, metal, glass, neon, typewriters and more.
• More than 80 themes and Material You colors, in light, dark and AMOLED modes.
• Mechanical keycaps in 17 shapes, keyboard cases, 27 fonts, lighting effects, and wood, metal or your own photo behind the keys.
• Key sounds that follow the skin, or your own, cut from a recording in My sounds. Vibration can be tuned.
• Large keys and a magnifying lens for low vision.

Privacy, in plain words
• Typing, autocorrect and learning work without the internet. What you type is not sent to us or to anyone else. The one exception is the corrected-words option below, if you turn it on.
• No account, no ads and no analytics of our own.
• What it learns stays in the app's private storage, is left out of Android's backups, and can be erased with one button.
• The microphone is used only for voice typing, while its panel is listening, and while you record in My sounds. Your voice stays on the phone unless you allow online recognition.
• The app goes online only for what you start or turn on: listing and downloading AI and speech models, keyboard languages, translation packs and fonts, or sending a crash report or a message to the developer. Once you open Translate, Google ML Kit sends Google technical usage data, never your text.
• Anonymous typing statistics are off until you turn them on. They hold no words unless you also choose to send corrected common words.
• Our privacy policy lists all that the app keeps and sends.

Source code
The app is free. Its source code is on GitHub under the PolyForm Noncommercial License, so anyone can check what it does.
```

## Lines that depend on the build

- **"Anonymous typing statistics ..."** The two Typing logs switches exist only in a build made with a crash relay address (`RelayLogs.available`). The release build has one (`release.yml` passes `tools/crash-relay-url.txt`). If the Play build has none, delete this bullet, and the "one exception" sentence of the first privacy bullet with it.
- **"sending a crash report or a message to the developer"** is true in both kinds of build. With the relay, the message goes to the developer privately; without it, the app opens GitHub in the browser.
- **Nothing here mentions Debug mode, test builds or updates from GitHub.** The text assumes the Play build of #180, without them. If Debug mode stays, the privacy bullets must say what it records and sends, and the listing must match the rewritten privacy policy.

- **"40 languages" and "speech models"** are true once the catalogue of packs is published ([`tools/packs/README.md`](../../tools/packs/README.md)): 3 languages are in the app, 37 more are in 38 packs (Portuguese has two), and the speech models come from the same catalogue. Do not put this text into the store before that. Count again when packs are added.
- **"More than 50 skins" and "more than 80 themes"**: 54 skins and 81 themes on 2026-12-22. Written as "more than" so that they stay true.
- **My sounds and the microphone** (#577) are in the Play build; its permission list has `RECORD_AUDIO`.

## Words avoided

Per Play's metadata policy: no "best", "#1", "top", "new" or "free" in the name, no other keyboards' names or comparisons, no calls to action, no emoji, and no keyword lists. "Free" appears once, as a plain fact in the last paragraph.
