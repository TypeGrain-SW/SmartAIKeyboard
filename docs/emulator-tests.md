# Tests on the emulator run on our keyboard

Android falls back to another keyboard whenever ours is installed, uninstalled or force-stopped. A
script that types on after that tests the other keyboard, and nothing on the screen of a script tells.
On 2026-12-24 a whole timing run went to the Google keyboard (#800).

**The rule:** every number, log or picture taken on an emulator comes from a guarded run, and the
report names the version of our build it ran on (the version name in Settings > About). A run that is
not guarded, or that the guard refused, counts for nothing.

## The guard: `tools/emulator/ourkbd.py`

Python 3 and adb, nothing else. `--serial` picks the device; else `ANDROID_SERIAL`, else the only one
attached. Exit code 0: our keyboard; 1: not ours, use no result; 2: refused, or no device.

```sh
python3 tools/emulator/ourkbd.py ensure --version 0.1.0-dev   # before a session: ours on, every other keyboard off, checked
python3 tools/emulator/ourkbd.py check --open                  # ours chosen, our build, its window open on the screen
python3 tools/emulator/ourkbd.py restore                       # after: the other keyboards on again
```

- `ensure` switches off the other keyboard apps and every other input method, the Google services'
  autofill one too: with only ours on, Android has nothing to fall back to, even after a force-stop.
- `check` reads the chosen keyboard, the owner of the keyboard window, our build's version name and our
  process. It changes nothing.
- `ensure` and `restore` refuse any device that is not an emulator: the guard never switches keyboards
  on a phone.

In a script, wrap the run in `guarded()`: it checks before and after, and that our keyboard kept the
same process all along; otherwise it raises `NotOurKeyboard`, and the results are thrown away.

```python
sys.path.insert(0, 'tools/emulator')
from ourkbd import guarded

with guarded(version='0.1.0-dev') as s:
    ...  # type and measure; report s['version'] with the results
```

Its self-test needs no device: `python3 tools/emulator/test_ourkbd.py`. CI runs it. The fixtures are
what an emulator printed in each case (`tools/emulator/fixtures/`).
