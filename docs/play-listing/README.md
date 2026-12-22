# Google Play listing (#63)

> **Draft for review.** Nothing here has been submitted to Google Play. Brought up to date on 2026-12-22 for the closed test (#675). Every file is a proposal for the maintainer, and the privacy parts also for the lawyer review of [docs/legal/](../legal/).

## Files

| File | What it holds |
|---|---|
| [listing-en.md](listing-en.md) | App name, short and full description in English, with character counts, the lines that depend on the build, and the words avoided. |
| [listing-ru.md](listing-ru.md) | The same in Russian, written for Russian readers. |
| [listing-he.md](listing-he.md) | The same in Hebrew, right to left. |
| [screenshots.md](screenshots.md) | Play's screenshot rules, the 8 phone and 8 tablet shots chosen from the Roborazzi goldens with captions in 3 languages, and the other graphics Play asks for. |
| [data-safety-form.md](data-safety-form.md) | The Data safety form answers, with both variants of #180, and the gaps found in `docs/legal/`. |
| [console-checklist.md](console-checklist.md) | Everything else Play Console asks for: app content, content rating, target audience, privacy policy URL, IME notes, AAB and signing, category and contact. |
| [closed-test-guide.md](closed-test-guide.md) | The guide for the closed test's testers, in English, Russian and Hebrew. |
| [`tools/make_play_screenshots.py`](../../tools/make_play_screenshots.py) | Composes the goldens into 1080 x 1920 store screenshots with captions, under `build/play-screenshots/` (not committed). |

## Sources of truth

- What the app does: the code on `master`, the [README](../../README.md) and `changes/`.
- Privacy: [privacy-policy.md](../legal/privacy-policy.md), [data-inventory.md](../legal/data-inventory.md) and [data-safety.md](../legal/data-safety.md). If this folder and `docs/legal/` disagree, `docs/legal/` wins and this folder is fixed.
- Play's rules: Play Console Help, read on 2026-12-12 and, for the pages linked in the checklist, again on 2026-12-22. Re-read before submitting.

## Decided

- **2026-12-15 (#454):** the application id `com.typegrain.keyboard` and our own signing key.
- **2026-12-22 (#675):** developer name TypeGrain; contact and developer e-mail typegrainsw@gmail.com; target age 13+; a personal developer account, so a closed test with 12 testers for 14 days, which starts with English, Russian and Hebrew. The public release waits for all languages (#476).
- **Done:** the Play build without Debug mode and updaters (#180), with the crash relay, the feedback form and the opt-in typing logs. Upload only that bundle.

## Open questions

1. **Law and disputes** for the [terms](../legal/terms-of-use.md#13-which-law-applies), and the **lawyer's review** of `docs/legal/`.
2. **Key backup:** where the two copies are kept.
3. **Rude jokes:** leave the 18+ sound pack out of the Play build, or declare its swear words in the content rating?
4. **The microphone mark on the comma key:** hide it until voice input exists (#53)?
5. **Privacy policy URL:** the GitHub file view is proposed. The page must lose its draft marks first, among them the item on Google Play's age signals, which the app does not read yet.
6. **Feedback messages:** how long they are kept in the private repository (the privacy policy must say it).
7. **AI-generated content:** add an in-app way to report a bad AI result?
8. **Feature graphic:** which variant.
9. **Category:** Tools is proposed.
10. **App name:** "Typegrain Keyboard" (EN), "Typegrain — клавиатура" (RU), "Typegrain – מקלדת" (HE), or one name for all.
11. **Translations:** a native read of the Russian and Hebrew texts.
12. **Screenshots:** record the chosen screens at full size for sharper images, and the Russian pages that have no golden?
