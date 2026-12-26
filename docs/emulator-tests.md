# Tests on the emulator run on our keyboard

Android falls back to another keyboard whenever ours is installed, uninstalled or force-stopped. A
script that types on after that tests the other keyboard, and nothing on the screen of a script tells.
On 2026-12-24 a whole timing run went to the Google keyboard (#800).

**The rule:** every number, log or picture taken on an emulator comes from a guarded run, and the
report names the version of our build it ran on (the version name in Settings > About). A run that is
not guarded, or that the guard refused, counts for nothing.

## The guard: `tools/emulator/ourkbd.py`

Python 3 and adb, nothing else. `--serial` picks the device; else `ANDROID_SERIAL`, else the only one
attached (none or several: refused). The serial is fixed then, and every adb command names it, so no
command can reach another device, such as a phone over Wi-Fi left alone when the emulator ends.
Exit code 0: our keyboard; 1: not ours, use no result; 2: refused, no device, or no adb.

```sh
python3 tools/emulator/ourkbd.py ensure --version phone-d275bf61   # before a session: ours on, every other keyboard off, checked
python3 tools/emulator/ourkbd.py check --open --isolated            # before and after each measurement
python3 tools/emulator/ourkbd.py restore                            # after: every keyboard on again
```

- `ensure` switches off the other keyboard apps and every other input method, the Google services'
  autofill one too: with only ours on, Android has nothing to fall back to, even after a force-stop.
  It reads both lists again afterwards and fails unless ours is the only input method on and no other
  keyboard app is.
- `check` reads the chosen keyboard, the owner of the keyboard window, our build's version name and our
  process. It changes nothing. Alone it also passes with the keyboard closed: for a measurement use
  `--open` (ours open on the screen) and, on an emulator after `ensure`, `--isolated` (ours the only
  keyboard on), before and after.
- `restore` switches every keyboard app and input method on, whatever was on before `ensure`.
- `ensure` and `restore` refuse any device that is not an emulator: the guard never switches keyboards
  on a phone.

In a script, wrap the run in `guarded()`: before and after, ours is chosen, open, and the only
keyboard on, and our keyboard kept the same process all along; otherwise it raises `NotOurKeyboard`,
and the results are thrown away. With no other keyboard on, a run cannot switch to one and back unseen.
On a phone, where nothing is switched off, pass `isolated=False`: such a switch then goes unseen.

```python
sys.path.insert(0, 'tools/emulator')
from ourkbd import guarded

with guarded(version='phone-d275bf61') as s:
    ...  # type and measure; report s['version'] with the results
```

Its self-test needs no device: `python3 tools/emulator/test_ourkbd.py`. CI runs it. The fixtures are
what an emulator printed in each case (`tools/emulator/fixtures/`).
