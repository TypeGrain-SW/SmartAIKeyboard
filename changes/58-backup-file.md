title: Backup and restore: your settings and words in one file, with an optional password
issue: 58
events: settings_backup, backup_saved, backup_restored
---
Settings > Backup and restore saves your settings, saved words and what the keyboard learned to one file you keep.
A password encrypts it; without one, the page says your words can be read in the file.
Restore checks the whole file first, asks before it replaces anything, and changes nothing if any part is wrong.

Test:
- Open Backup and restore, tap Save to a file, type a password twice and save it to Downloads.
- Change the theme and delete a saved word, then Restore from a file, pick the backup and type the password: both come back.
- Restore again with a wrong password: it says "Wrong password, or the file is damaged" and nothing changes.
- Save once more with Save without, and restore that file: no password is asked for.
- Pick a file that is not a backup (a photo or a text file): it says so and nothing changes.

Watch for:
- A word typed right after a restore that does not show the restored words in suggestions.
- A save to a cloud folder that ends with an empty file or no message.
