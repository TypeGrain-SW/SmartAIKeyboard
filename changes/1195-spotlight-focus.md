title: TalkBack finds a setting from the search that is redrawn at once
issue: 1195
---
A setting opened from the settings search and redrawn at once (Filters on Models) now gets the TalkBack focus.

Test:
- With TalkBack on, search the settings for Filters and open the result: TalkBack reads the Filters button.

Watch for:
- The focus jumping back after you have already swiped to another control.
