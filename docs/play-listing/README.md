# Google Play listing (#63)

> On 2027-01-02 version 0.2.5 (build 205) was in Google's review for the closed test and live in the internal test. These pages were brought up to date on 2026-12-26 for the first tests (#675), and the contact addresses and test pages on 2027-01-02. Every file is a proposal for the maintainer.

## Files

| File | What it holds |
|---|---|
| [listing-en.md](listing-en.md) | App name, short and full description in English, with character counts, the lines that depend on the build, and the words avoided. |
| [listing-ru.md](listing-ru.md) | The same in Russian, written for Russian readers. |
| [listing-he.md](listing-he.md) | The same in Hebrew, right to left. |
| [screenshots.md](screenshots.md) | Play's screenshot rules, the 8 phone shots, and 8 tablet shots for later, chosen from the Roborazzi goldens with captions in 3 languages, and the other graphics Play asks for. |
| [data-safety-form.md](data-safety-form.md) | The Data safety form answers, with both variants of #180, and the gaps found in `docs/legal/`. |
| [console-checklist.md](console-checklist.md) | Everything else Play Console asks for: app content, content rating, target audience, privacy policy URL, IME notes, AAB and signing, category and contact. |
| [closed-test-guide.md](closed-test-guide.md) | The guide for the closed test's testers, in English, Russian and Hebrew. |
| [`tools/make_play_screenshots.py`](../../tools/make_play_screenshots.py) | Composes the goldens into 1080 x 1920 store screenshots with captions, under `build/play-screenshots/` (not committed). |

## Sources of truth

- What the app does: the code on `master`, the [README](../../README.md) and `changes/`.
- Privacy: [privacy-policy.md](../legal/privacy-policy.md), [data-inventory.md](../legal/data-inventory.md) and [data-safety.md](../legal/data-safety.md). If this folder and `docs/legal/` disagree, `docs/legal/` wins and this folder is fixed.
- Play's rules: Play Console Help, read on 2026-12-12 and, for the pages linked in the checklist, again on 2026-12-22. Re-read before submitting. The test rules were read again on 2026-12-26.

## Decided

- **2026-12-15 (#454):** the application id `com.typegrain.keyboard` and our own signing key.
- **2026-12-22 (#675):** developer name TypeGrain; contact and developer e-mail typegrainsw@gmail.com; target age 13+; a personal developer account, so a closed test with 12 testers for 14 days, which starts with English, Russian and Hebrew. The public release waits for all languages (#476).
- **2026-12-22, later that day:** the app names in the three listing pages; category Tools; feedback messages are kept for one year; the law of Israel and the competent courts in Israel for the [terms](../legal/terms-of-use.md#13-which-law-applies); no tablet screenshots in the closed test; the microphone mark on the comma key is hidden until voice input exists (#692, #53).
- **2026-12-22, last:** the feature graphic is the owner's own picture, [feature-graphic.png](feature-graphic.png). The 18+ sounds "Rude jokes" are left out of the Play build only (#695), so upload only a bundle that contains #695. The steampunk skins (#556) must be in the build before the listing goes public, as the picture shows one. Feedback older than a year is to be deleted by a scheduled job (#694). A bad AI result can be reported from inside the app (#676). **#676, #692 and #695 must be in the bundle before the first upload.**
- **Since policy 1.1 (1 January 2027):** the policy, the terms and the testers' guide name support@typegrain-sw.com, and privacy@typegrain-sw.com for privacy. The Play listing still shows the address of 2026-12-22 and no website (seen 2027-01-02); support@typegrain-sw.com and <https://typegrain-sw.com> are proposed, not decided. The privacy policy's URL is the page that the app itself links to, [privacy-policy.md on `master`](https://github.com/TypeGrain-SW/SmartAIKeyboard/blob/master/docs/legal/privacy-policy.md).
- **Done:** the Play build without Debug mode and updaters (#180), with the crash relay, the feedback form and the opt-in typing logs. Upload only that bundle.

## Open questions

No lawyer reviews `docs/legal/` before the first test (the owner's decision of 2026-12-26).

1. **Key backup:** where the two copies are kept.
2. **Translations:** a native read of the Russian and Hebrew texts.
3. **Screenshots:** record the chosen screens at full size for sharper images, and the Russian page of My sounds?
