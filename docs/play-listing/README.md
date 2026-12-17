# Google Play listing (#63)

> **Draft for review.** Nothing here has been submitted to Google Play. Every file is a proposal for the maintainer, and the privacy parts also for the lawyer review of [docs/legal/](../legal/).

## Files

| File | What it holds |
|---|---|
| [listing-en.md](listing-en.md) | App name, short and full description in English, with character counts, the lines that depend on the build, and the words avoided. |
| [listing-ru.md](listing-ru.md) | The same in Russian, written for Russian readers. |
| [listing-he.md](listing-he.md) | The same in Hebrew, right to left. |
| [screenshots.md](screenshots.md) | Play's screenshot rules, the 8 phone and 8 tablet shots chosen from the Roborazzi goldens with captions in 3 languages, and the other graphics Play asks for. |
| [data-safety-form.md](data-safety-form.md) | The Data safety form answers, with both variants of #180, and the gaps found in `docs/legal/`. |
| [console-checklist.md](console-checklist.md) | Everything else Play Console asks for: app content, content rating, target audience, privacy policy URL, IME notes, AAB and signing, category and contact. |
| [`tools/make_play_screenshots.py`](../../tools/make_play_screenshots.py) | Composes the goldens into 1080 x 1920 store screenshots with captions, under `build/play-screenshots/` (not committed). |

## Sources of truth

- What the app does: the code on `master`, the [README](../../README.md) and `changes/`.
- Privacy: [privacy-policy.md](../legal/privacy-policy.md), [data-inventory.md](../legal/data-inventory.md) and [data-safety.md](../legal/data-safety.md). If this folder and `docs/legal/` disagree, `docs/legal/` wins and this folder is fixed.
- Play's rules: Play Console Help, read on 2026-12-12. Re-read before submitting.

## Open questions

1. **#180 (done):** the Play build (`./gradlew :app:bundlePlay`) leaves out Debug mode, the dev updates and the release updater of #335, with both install permissions; CI checks it. The listings, the privacy policy and the Data safety answers all assume it: upload only that bundle.
2. **Relay in the Play build:** keep the crash relay, the feedback form and the Typing logs switches? The listings and the form assume yes; without it, drop the typing-stats bullet.
3. **Privacy policy:** finish the lawyer review, then publish it at a stable URL (GitHub Pages or the current blob link) and use that URL in the app and in Play Console.
4. **Contact:** a dedicated project email for the listing and the policy's private contact channel; not a personal address.
5. **Target audience** (13+ or 18+), **category** (Tools proposed), **developer name**, **account type** (the 12-tester closed test).
6. **AI-generated content:** add an in-app way to report a bad AI result?
7. **Feature graphic:** new 1024 x 500 art; the social preview shows the old mark (its label now says "SOURCE AVAILABLE" instead of "OPEN SOURCE", #316).
8. **Translations:** a native read of the RU and HE texts; keep the note that Settings are still in English until they are translated.
9. **App name:** "Typegrain Keyboard" (EN), "Typegrain — клавиатура" (RU), "Typegrain – מקלדת" (HE), or one name for all.
10. **Screenshots:** record the chosen screens at full size for sharper images? Add shots of real typing, Translate and the clipboard?
11. **applicationId:** `com.typegrain.keyboard`, decided in #454 before the first upload (it can never change afterwards).
12. **docs/legal updates:** cover the typing logs of #336 in `data-safety.md` and the release updater of #335 in `data-inventory.md`.
