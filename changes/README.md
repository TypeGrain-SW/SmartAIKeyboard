# Change notes

One small file per user-visible change. The build collects them into the app (About > What's new
and About > Test guide, #223), dated by the commit that last touched each file: with squashed PRs,
the day it was merged. A note written after its change was merged gives that time in `merged:`. A note is its own file, so parallel PRs never conflict, and nothing is typed
twice.

Every PR with a user-visible change adds one note. `ChangeNotesTest` checks every note here and
fails the build on a mistake.

## File name

`<issue>-<slug>.md`: lowercase letters, digits and dashes, e.g. `217-draw-me.md`. With no issue,
use the PR number. The name is the note's id on the phone: do not rename a merged note.

## Format

```
title: Draw me: a word becomes an emoji drawn as ASCII art
issue: 217
pr: 221
events: draw_me, tool_draw_me
---
Type a word and tap Draw me: the keyboard picks an emoji and draws it with characters.

Test:
- Type "a rose", open the tools (grid button) and tap Draw me.
- Change the style and the width, then insert it.

Watch for:
- Art that breaks lines in a chat app.
```

Header (`key: value` lines, then a line `---`):

| Key | | |
|---|---|---|
| `title` | required | One line, at most 90 characters. |
| `issue` | `issue` or `pr` required | Issue numbers, digits only, comma-separated. |
| `pr` | | The PR number. Often unknown when the note is written: add it later or leave it out. |
| `merged` | optional | `YYYY-MM-DDTHH:MM:SSZ` (UTC): when the change was merged. Only for a note written after its PR merged (the backfilled notes of #223 carry their PR's `mergedAt`); it dates the note instead of the note's own commit. A new note needs none. |
| `events` | optional | Event names (`DebugLog.event`) that mean "this was tried", comma-separated. |
| `tested` | optional | `YYYY-MM-DD`: already seen tested on the phone when the note was written. |

No other keys. Body: what changed (1-3 lines), then `Test:` with `- ` steps (at least one), then
optionally `Watch for:` with `- ` items. One line per item.

## Events: how "tried" is decided

The keyboard counts the names of its own events on the phone (never their fields or anything
typed, and nothing in password or private fields), also when debug mode is off. A note counts as
tried once one of its `events` is seen after the build with the note was installed. Useful names:

- `tool_<tool>` when a tool is used from the toolbar or tools panel: `tool_style`, `tool_translate`,
  `tool_fix_errors`, `tool_punctuation`, `tool_clipboard`, `tool_edit`, `tool_language`, `tool_emoji`,
  `tool_settings`, `tool_one_handed`, `tool_keyboard_mode`, `tool_picture_art`, `tool_draw_me`, `tool_lens`.
- `settings_<page>` when a settings page opens: `settings_themes`, `settings_keys`,
  `settings_learned_words`, ... (the page names of `SettingsPage`, lowercase).
- Any other `DebugLog.event` name, e.g. `translate`, `picture_art`, `draw_me`, `clip_history_paste`.

Avoid `key` and `field`: they fire on every key press. A note without events is marked Done by hand
in the test guide.
