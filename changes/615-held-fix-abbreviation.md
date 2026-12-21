title: After you fix тв to ты by hand, тв mid-sentence no longer becomes ТВ
issue: 615
---
After you have changed `тв` to `ты` by hand once, a lowercase `тв` in the middle of a sentence, for example after `что`, is no longer turned into `ТВ`. The keyboard leaves `тв` as typed and shows `ты` first above the keyboard, with `ТВ` next to it. `ТВ` typed in capitals stays.

Test:
- In Russian, once change a typed `тв` to `ты` by hand. Then type `что тв` and press Space. Check that `тв` stays, with `ты` and `ТВ` above the keyboard.
- Type `что ТВ` in capitals and press Space. Check that `ТВ` stays.
- Start a sentence with `тв` (the keyboard capitalises it) and press Space. Check for `Ты`.

Watch for:
- A `тв` you meant as `ТВ` now stays lowercase once you have changed `тв` to `ты` by hand: after `что`, and usually also on its own or after `по`. Tap `ТВ` above the keyboard.
- `Тв` typed with Shift at the start of a sentence now stays `Тв` after that fix (it used to become `ТВ`).
