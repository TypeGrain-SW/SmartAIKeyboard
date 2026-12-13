title: Names get their capital letter: countries, cities, companies, people
issue: 370
events: settings_typing
---
A name typed in lower case gets its capital letter when you press Space, also in the middle of a sentence and when a typo is corrected: `paris` becomes `Paris`, `youtube` becomes `YouTube`. In English, days, months, languages and nationalities get it too (`monday`, `english`), and so does `i`; in Russian they stay in lower case, as Russian writes them. A word that is also an ordinary word, such as `turkey` or `роза`, is left as typed and only offered above the keys; so is a unit named after a person, such as `newton` or `tesla`, and a name whose other form is an everyday word, such as `dungeons` (`dungeon`). Settings > Typing > Capitalize names (on by default) turns it off.

Test:
- Type `we went to paris `: it becomes `we went to Paris `.
- Type `watch it on youtube `: it becomes `YouTube`.
- Type `я живу в москве `: it becomes `в Москве`.
- Type `a turkey `: it stays `turkey`, and `Turkey` is offered above the keys while you type it.
- Type `во втором томе `, `один боб ` and `a valentine `: they stay in lower case.
- Type `explore the dungeons `, `tax dodgers ` and `the scent of musk `: they stay in lower case.
- Type `a force of one newton `, `a field of one tesla ` and `сила в один ньютон `: they stay in lower case, and `Newton` is offered above the keys.
- Type `i18n `, `my username is paris123 `, `user_paris `, `mail paris@example.com ` and `youtube.7z `: they stay in lower case.
- Type `user_pariss` and watch the middle word above the keys: it shows `paris`, without the capital, and Space puts in `paris`.
- Type `paris `, then press Delete right away: it goes back to `paris`. Type `paris ` again: it stays in lower case. Type `or parsi `: it is corrected to `paris`, still in lower case.
- Type `в понедельник ` and `in english `: Russian stays `понедельник`, English becomes `English`.
- Type `so do i. `: it becomes `so do I. `. Type `i.e. ` and `see youtube.com `: they stay in lower case.
- Type `visit.london ` and `www.paris.com `: they stay in lower case. Type `it was paris. london is `: it becomes `it was Paris. London is `.
- Turn off Settings > Typing > Capitalize names, type `paris `: it stays `paris`.

Watch for:
- An ordinary word that gets a capital letter it should not have.
- An abbreviation or address with periods (`i.e.`, `e.g.`, `site.com`) that keeps a capital.
- A name you typed in capitals, or with a capital in the middle, that is changed.
