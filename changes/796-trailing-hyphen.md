title: A hyphen at the end of a word no longer disappears
issue: 796
---
A word typed with a hyphen at its end, such as привет- or пред- in "пред- и пост-", lost its hyphen at the next Space, Enter or comma, because the autocorrection read the hyphen as a slip and took it out. Now a word with a hyphen at its start or end stays exactly as typed, in every language. Hyphens inside a word are checked as before: ктото still becomes кто-то, and кто–то with a dash becomes кто-то.

Test:
- Type привет- and a space, then привет- and a comma, then привет- and Enter: the hyphen stays each time.
- Type пред- и пост- and a space: it stays as typed.
- Type ктото and a space: it becomes кто-то.

Watch for:
- A word with a hyphen at its end that you wanted corrected: it now stays as typed.
