title: Crash dumps stay in the relay's private storage and are deleted within 30 days
issue: 257
events: settings_help
---
A crash dump sent through the crash relay no longer goes to any repository: the relay keeps it in its own private storage, deletes it once it is processed, and at most 30 days after it arrived.
The relay's consent dialog and the crash card's note say so.

Test:
- In a build with the crash relay, after a crash, open Settings > Help & feedback, tap Report on the crash card and read the consent dialog: it says the dump stays in the relay's own storage and is deleted at the latest 30 days after it arrives.
- Read the note on the crash card: it no longer mentions a private repository.

Watch for:
- Any text in the app that still says the dump goes to the developer's private repository.
