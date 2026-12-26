"""Every test on the emulator must run on our keyboard (#800). This makes sure of it, and refuses results that do not.

Android falls back to another keyboard whenever ours is installed, uninstalled or force-stopped. A test
that types on after that measures that other keyboard instead: on 2026-12-24 a whole timing run went to
the Google keyboard. With no other keyboard switched on, the fallback cannot happen.

Command line (exit code 0: our keyboard; 1: not ours, use no result; 2: refused or no device):
    python3 tools/emulator/ourkbd.py ensure  [--version V]          ours on, every other keyboard off, then check
    python3 tools/emulator/ourkbd.py check   [--version V] [--open]  check only; --open: ours open on the screen
    python3 tools/emulator/ourkbd.py restore                         the other keyboards on again

--serial picks the device (else ANDROID_SERIAL, else the only one attached); ADB names the adb to run.
ensure and restore change settings: they refuse any device that is not an emulator. check only reads.

In a script:
    sys.path.insert(0, 'tools/emulator')
    from ourkbd import guarded
    with guarded(version='0.1.0-dev') as s:   # NotOurKeyboard before, or after when it was not ours all along
        ... type and measure; report s['version'] with the results ...
"""
import argparse
import contextlib
import os
import re
import subprocess
import sys
import time

PACKAGE = 'com.typegrain.keyboard'
IME = PACKAGE + '/com.github.dm17ryk.smartaikeyboard.ime.LlmKeyboardService'
# Keyboards switched off whole: Google's, SwiftKey, Brams, and our app under its old id (the bridge, #456).
RIVALS = ('com.google.android.inputmethod.latin', 'com.touchtype.swiftkey', 'com.adrienmaciel.bramskeyboard',
          'com.github.dm17ryk.smartaikeyboard')
# How long Android takes to bind the keyboard chosen, before it is checked.
SETTLE_S = 3.0


class NotOurKeyboard(RuntimeError):
    """The test ran, or would run, on another keyboard: its results count for nothing."""


class NotAnEmulator(RuntimeError):
    """The device is no emulator: nothing that changes a setting is done on it."""


class DeviceError(RuntimeError):
    """adb could not reach the device."""


class Device:
    """A device through adb: [serial], else ANDROID_SERIAL, else the only one attached."""

    def __init__(self, serial=None, adb=None):
        self.serial = serial or os.environ.get('ANDROID_SERIAL') or None
        self.adb = adb or os.environ.get('ADB') or 'adb'

    def shell(self, command):
        """What [command] prints on the device; a command that fails on the device prints nothing (pidof)."""
        args = [self.adb] + (['-s', self.serial] if self.serial else []) + ['shell', command]
        done = subprocess.run(args, capture_output=True, timeout=60)
        error = done.stderr.decode('utf-8', 'replace').strip()
        if done.returncode != 0 and error.startswith(('error:', 'adb:')):
            raise DeviceError(error)
        return done.stdout.decode('utf-8', 'replace').replace('\r\n', '\n').strip()


# ------------------------------------------------------------------ what the device's output says

def props(getprop):
    """getprop's output as a dict: "[ro.hardware]: [ranchu]" lines."""
    return dict(re.findall(r'(?m)^\[([^\]]+)\]: \[([^\]]*)\]', getprop))


def is_emulator(getprop):
    """Whether getprop's output is an emulator's: the kernel or the boot says qemu, or the hardware is the emulator's."""
    p = props(getprop)
    return '1' in (p.get('ro.kernel.qemu'), p.get('ro.boot.qemu')) or p.get('ro.hardware') in ('ranchu', 'goldfish')


def window_owner(windows):
    """The package of the keyboard window in "dumpsys window windows"; None when there is none."""
    owner = None
    for block in re.split(r'(?m)^\s*Window #\d+ ', windows):
        if re.match(r'Window\{\S+ u\d+ InputMethod\}', block):
            found = re.search(r'\bpackage=(\S+)', block)
            owner = found.group(1) if found else None
    return owner


def version_name(package_dump, package=PACKAGE):
    """Our build's version name in "dumpsys package"; None when it is not installed."""
    if f'Package [{package}]' not in package_dump:
        return None
    found = re.search(r'\bversionName=(\S+)', package_dump)
    return found.group(1) if found else None


def input_shown(input_method):
    """Whether "dumpsys input_method" says a keyboard is open on the screen."""
    return 'mInputShown=true' in input_method


def ime_ids(listing):
    """The keyboards (input methods) "ime list -s" names, one per line."""
    return [line.strip() for line in listing.split('\n') if '/' in line]


# ------------------------------------------------------------------ the decision

def state(device):
    """What the device says right now: the chosen keyboard, our build, our process, the keyboard window and whether it is open."""
    return {
        'ime': device.shell('settings get secure default_input_method'),
        'version': version_name(device.shell(f'dumpsys package {PACKAGE}')),
        'pid': device.shell(f'pidof {PACKAGE}') or None,
        'window': window_owner(device.shell('dumpsys window windows')),
        'shown': input_shown(device.shell('dumpsys input_method')),
    }


def faults(s, version=None, opened=False):
    """Why [s] is no test of our keyboard; empty when it is. [opened]: ours must be open on the screen too."""
    out = []
    if s['ime'] != IME:
        out.append(f"the chosen keyboard is {s['ime'] or 'none'}")
    if s['version'] is None:
        out.append('our keyboard is not installed')
    elif version and s['version'] != version:
        out.append(f"the build is {s['version']}, not {version}")
    if s['window'] and s['window'] != PACKAGE:
        out.append(f"the keyboard window belongs to {s['window']}")
    if opened and not (s['shown'] and s['window'] == PACKAGE and s['pid']):
        out.append('our keyboard is not open on the screen')
    return out


def check(version=None, opened=False, device=None):
    """The state when it is a test of our keyboard; NotOurKeyboard otherwise. Reads only."""
    s = state(device or Device())
    wrong = faults(s, version, opened)
    if wrong:
        raise NotOurKeyboard('; '.join(wrong))
    return s


# ------------------------------------------------------------------ what changes settings: emulators only

def only_emulator(device):
    """NotAnEmulator unless [device] is an emulator. Run before anything that changes a setting."""
    if not is_emulator(device.shell('getprop')):
        raise NotAnEmulator(f"{device.serial or 'the device'} is no emulator: this tool switches no keyboard on a phone")


def ensure(version=None, device=None, wait=time.sleep):
    """
    On an emulator only: the other keyboards off (their apps, and every other input method, such as the
    Google services' autofill one Android falls back to when ours is force-stopped), ours on and chosen,
    then checked.
    """
    device = device or Device()
    only_emulator(device)
    enabled = device.shell('pm list packages -e').split()
    for rival in RIVALS:
        if f'package:{rival}' in enabled:
            device.shell(f'pm disable-user --user 0 {rival}')
    for ime in ime_ids(device.shell('ime list -s')):
        if ime != IME:
            device.shell(f'ime disable {ime}')
    device.shell(f'ime enable {IME}')
    device.shell(f'ime set {IME}')
    wait(SETTLE_S)
    return check(version, device=device)


def restore(device=None):
    """On an emulator only: the rival apps and every input method on again. Ours stays the one chosen."""
    device = device or Device()
    only_emulator(device)
    disabled = device.shell('pm list packages -d').split()
    for rival in RIVALS:
        if f'package:{rival}' in disabled:
            device.shell(f'pm enable {rival}')
    for ime in ime_ids(device.shell('ime list -a -s')):
        if ime != IME:
            device.shell(f'ime enable {ime}')


@contextlib.contextmanager
def guarded(version=None, opened=True, device=None):
    """Our keyboard before and after, by the same process all along; else NotOurKeyboard, and the results count for nothing."""
    device = device or Device()
    before = check(version, opened, device)
    yield before
    after = check(version, opened, device)
    if after['pid'] != before['pid']:
        raise NotOurKeyboard(f"our process was restarted on the way ({before['pid']} to {after['pid']})")


def main(argv=None, device=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument('what', choices=('ensure', 'check', 'restore'))
    p.add_argument('--version', help="the version name our build must have (Settings > About)")
    p.add_argument('--open', action='store_true', help='check: ours must be open on the screen too')
    p.add_argument('--serial', help='the adb serial of the device')
    a = p.parse_args(argv)
    device = device or Device(a.serial)
    try:
        if a.what == 'restore':
            restore(device)
            print('the other keyboards are on again; ours is still the one chosen')
            return 0
        s = ensure(a.version, device) if a.what == 'ensure' else check(a.version, a.open, device)
    except NotOurKeyboard as e:
        print(f'NOT OUR KEYBOARD: {e}. Use no result of this device.')
        return 1
    except (NotAnEmulator, DeviceError) as e:
        print(f'REFUSED: {e}')
        return 2
    print(f"our keyboard: {s['version']}, process {s['pid']}, open {s['shown'] and s['window'] == PACKAGE}")
    return 0


if __name__ == '__main__':
    sys.exit(main())
