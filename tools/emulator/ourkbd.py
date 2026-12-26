"""Every test on the emulator must run on our keyboard (#800). This makes sure of it, and refuses results that do not.

Android falls back to another keyboard whenever ours is installed, uninstalled or force-stopped. A test
that types on after that measures that other keyboard instead: on 2026-12-24 a whole timing run went to
the Google keyboard. With no other keyboard switched on, the fallback cannot happen.

Command line (exit code 0: our keyboard; 1: not ours, use no result; 2: refused or no device):
    python3 tools/emulator/ourkbd.py ensure  [--version V]     ours on, every other keyboard off, then checked
    python3 tools/emulator/ourkbd.py check   [--version V] [--open] [--isolated]
                                    check only; --open: ours open on the screen; --isolated: the only keyboard on
    python3 tools/emulator/ourkbd.py restore                    every keyboard on again, whatever was on before

--serial picks the device (else ANDROID_SERIAL, else the only one attached); it is fixed then, and every
adb command names it. ADB names the adb to run. ensure and restore change settings: they refuse any
device that is not an emulator. check only reads.

In a script:
    sys.path.insert(0, 'tools/emulator')
    from ourkbd import guarded
    with guarded(version='phone-d275bf61') as s:   # NotOurKeyboard before, or after when it was not ours all along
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
# How long one adb command may take before the device counts as gone.
ADB_TIMEOUT_S = 60


class NotOurKeyboard(RuntimeError):
    """The test ran, or would run, on another keyboard: its results count for nothing."""


class NotAnEmulator(RuntimeError):
    """The device is no emulator: nothing that changes a setting is done on it."""


class DeviceError(RuntimeError):
    """adb could not reach the device."""


class Device:
    """
    One device through adb: [serial], else ANDROID_SERIAL, else the only one attached. The serial is fixed
    here and every command names it, so no later command can reach another device (a phone over Wi-Fi
    left alone when the emulator ends).
    """

    def __init__(self, serial=None, adb=None, run=None):
        self.adb = adb or os.environ.get('ADB') or 'adb'
        self._run = run or subprocess.run
        self._emulator = None  # whether this serial passed as an emulator; asked once, by require_emulator
        self.serial = serial or os.environ.get('ANDROID_SERIAL') or self._only_device()

    def _adb(self, args, strict=False):
        """What adb prints; DeviceError when adb itself fails, or with [strict] when the command fails on the device."""
        try:
            done = self._run([self.adb] + args, capture_output=True, timeout=ADB_TIMEOUT_S)
        except FileNotFoundError:
            raise DeviceError(f'no adb to run ({self.adb}): put it on the PATH or name it in ADB') from None
        except subprocess.TimeoutExpired:
            raise DeviceError(f"adb {' '.join(args)}: no answer in {ADB_TIMEOUT_S} s") from None
        error = done.stderr.decode('utf-8', 'replace').strip()
        # adb's own errors start "error:", "adb:", or "adb.exe:" on Windows ("adb.exe: device '...' not found").
        if done.returncode != 0 and (strict or re.match(r'(error|adb(\.exe)?):', error)):
            raise DeviceError(error or f"adb {' '.join(args)} failed with exit code {done.returncode}")
        return done.stdout.decode('utf-8', 'replace').replace('\r\n', '\n').strip()

    def _only_device(self):
        lines = self._adb(['devices']).split('\n')
        serials = [line.split('\t')[0] for line in lines if line.endswith('\tdevice')]
        if len(serials) != 1:
            raise DeviceError('no device attached' if not serials else
                              f"{len(serials)} devices attached ({', '.join(serials)}): name one with --serial or ANDROID_SERIAL")
        return serials[0]

    def shell(self, command):
        """What [command] prints on this device; for reading only. A command that fails there prints nothing (pidof)."""
        return self._adb(['-s', self.serial, 'shell', command])

    def require_emulator(self):
        """NotAnEmulator unless this serial is an emulator."""
        if self._emulator is None:
            self._emulator = is_emulator(self.shell('getprop'))
        if not self._emulator:
            raise NotAnEmulator(f'{self.serial} is no emulator: this tool switches no keyboard on a phone')

    def change(self, command):
        """
        The one way to run a command that changes a setting: on this serial, only when it is an emulator;
        DeviceError when the command fails.
        """
        self.require_emulator()
        return self._adb(['-s', self.serial, 'shell', command], strict=True)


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


def isolation(device):
    """Why another keyboard could still take over; empty when ours is the only input method on and no rival app is. Reads only."""
    out = []
    imes = ime_ids(device.shell('ime list -s'))
    if IME not in imes:
        out.append('our keyboard is not switched on')
    others = [ime for ime in imes if ime != IME]
    if others:
        out.append('other keyboards are on: ' + ', '.join(others))
    packages = device.shell('pm list packages -e').split()
    if not packages:
        out.append('the apps switched on could not be read')
    rivals = [rival for rival in RIVALS if f'package:{rival}' in packages]
    if rivals:
        out.append('other keyboard apps are on: ' + ', '.join(rivals))
    return out


def check(version=None, opened=False, device=None, isolated=False):
    """
    The state when it is a test of our keyboard; NotOurKeyboard otherwise. Reads only.
    [isolated]: ours must also be the only keyboard on, as ensure leaves it.
    """
    device = device or Device()
    s = state(device)
    wrong = faults(s, version, opened) + (isolation(device) if isolated else [])
    if wrong:
        raise NotOurKeyboard('; '.join(wrong))
    return s


# ------------------------------------------------------------------ what changes settings: emulators only

def listed(device, command):
    """What [command] lists; DeviceError when it lists nothing, as no device in use has no app or no input method."""
    text = device.shell(command)
    if not text:
        raise DeviceError(f'"{command}" listed nothing')
    return text


def ensure(version=None, device=None, wait=time.sleep):
    """
    On an emulator only: the other keyboards off (their apps, and every other input method, such as the
    Google services' autofill one Android falls back to when ours is force-stopped), ours on and chosen,
    then checked: ours, and the only keyboard on.
    """
    device = device or Device()
    device.require_emulator()
    enabled = listed(device, 'pm list packages -e').split()
    imes = ime_ids(listed(device, 'ime list -s'))
    for rival in RIVALS:
        if f'package:{rival}' in enabled:
            device.change(f'pm disable-user --user 0 {rival}')
    for ime in imes:
        if ime != IME:
            device.change(f'ime disable {ime}')
    device.change(f'ime enable {IME}')
    device.change(f'ime set {IME}')
    wait(SETTLE_S)
    return check(version, device=device, isolated=True)


def restore(device=None):
    """
    On an emulator only: the rival apps and every input method on, all of them, whatever was on before
    ensure. Ours stays the one chosen.
    """
    device = device or Device()
    device.require_emulator()
    disabled = device.shell('pm list packages -d').split()
    for rival in RIVALS:
        if f'package:{rival}' in disabled:
            device.change(f'pm enable {rival}')
    for ime in ime_ids(listed(device, 'ime list -a -s')):
        if ime != IME:
            device.change(f'ime enable {ime}')


@contextlib.contextmanager
def guarded(version=None, opened=True, isolated=True, device=None):
    """
    Our keyboard before and after, the only one on, by the same process all along; else NotOurKeyboard,
    and the results count for nothing. With no other keyboard on, the run cannot switch to one and back
    unseen. [isolated]=False only for a phone, where nothing is switched off: such a switch goes unseen.
    """
    device = device or Device()
    before = check(version, opened, device, isolated)
    yield before
    after = check(version, opened, device, isolated)
    if after['pid'] != before['pid']:
        raise NotOurKeyboard(f"our process was restarted on the way ({before['pid']} to {after['pid']})")


def main(argv=None, device=None):
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument('what', choices=('ensure', 'check', 'restore'))
    p.add_argument('--version', help="the version name our build must have (Settings > About)")
    p.add_argument('--open', action='store_true', help='check: ours must be open on the screen too')
    p.add_argument('--isolated', action='store_true', help='check: ours must be the only keyboard on, as ensure leaves it')
    p.add_argument('--serial', help='the adb serial of the device')
    a = p.parse_args(argv)
    try:
        device = device or Device(a.serial)
        if a.what == 'restore':
            restore(device)
            print('every keyboard is on again; ours is still the one chosen')
            return 0
        s = ensure(a.version, device) if a.what == 'ensure' else check(a.version, a.open, device, a.isolated)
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
