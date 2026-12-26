"""Self-test of tools/emulator/ourkbd.py (#800); no device needed. Run: python3 tools/emulator/test_ourkbd.py

The fixtures are what an Android 16 emulator printed (fixtures/<state>/), cut to the lines the tool reads:
    ours_open       ours chosen and open in a text field
    ours_hidden     the same with the keyboard closed
    ours_restarted  ours open again after a force-stop, in a new process
    ours_stopped    ours force-stopped: Android chose the Google services' autofill keyboard
    fallback_open   that autofill keyboard open in a text field
    rival_open      the Google keyboard chosen and open
A phone's getprop is written here by hand: the tool is never run against a phone to get one.
"""
import contextlib
import io
import os
import subprocess
import sys
import unittest
from unittest import mock

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import ourkbd  # noqa: E402

FIXTURES = os.path.join(HERE, 'fixtures')

# What a phone's getprop says about itself: no qemu, its own hardware.
PHONE_PROPS = '[ro.build.characteristics]: [nosdcard]\n[ro.hardware]: [qcom]\n[ro.product.model]: [Pixel 8]\n'

# What only reads the device; any other command changes something.
READS = ('getprop', 'settings get ', 'dumpsys ', 'pidof ', 'pm list packages', 'ime list')

LATIN = 'com.google.android.inputmethod.latin'
AUTOFILL = 'com.google.android.gms/.autofill.service.AutofillInputMethodServiceProxy'
VOICE = 'com.google.android.tts/com.google.android.apps.speech.tts.googletts.settings.asr.voiceime.VoiceInputMethodService'
BRAILLE = 'com.google.android.marvin.talkback/com.google.android.accessibility.brailleime.BrailleIme'


def fixture(*path):
    with open(os.path.join(FIXTURES, *path), encoding='utf-8') as f:
        return f.read().strip()


def done(args, out='', err='', code=0):
    return subprocess.CompletedProcess(args, code, out.encode(), err.encode())


class FakeDevice(ourkbd.Device):
    """
    The real Device over a fake adb: answers each command with the fixtures of [state], keeps which apps
    and input methods are on as the commands switch them, and records every command it was sent.
    """

    def __init__(self, state='ours_open', getprop=None, packages=(ourkbd.PACKAGE, 'com.android.settings', LATIN),
                 imes=None):
        super().__init__(serial='emulator-5554', adb='adb', run=self.adb_run)
        self.state = state
        self.getprop = getprop if getprop is not None else fixture('ours_open', 'props.txt')
        self.all_packages = set(packages) | {LATIN}
        self.packages = set(packages)
        self.all_imes = ourkbd.ime_ids(fixture('ime_list_all.txt'))
        enabled = ourkbd.ime_ids(fixture('ime_list_enabled.txt'))
        self.order = enabled + [ime for ime in self.all_imes if ime not in enabled]  # "ime list -s" lists in this order
        self.imes = set(enabled if imes is None else imes)
        self.sent = []

    def adb_run(self, args, capture_output, timeout):
        assert args[:4] == ['adb', '-s', 'emulator-5554', 'shell'], args
        self.sent.append(args[4])
        return done(args, self.answer(args[4]))

    def answer(self, command):
        files = {
            'settings get secure default_input_method': 'ime.txt',
            f'dumpsys package {ourkbd.PACKAGE}': 'package.txt',
            f'pidof {ourkbd.PACKAGE}': 'pid.txt',
            'dumpsys window windows': 'window.txt',
            'dumpsys input_method': 'input_method.txt',
        }
        if command in files:
            return fixture(self.state, files[command])
        if command == 'getprop':
            return self.getprop
        if command == 'ime list -s':
            return '\n'.join(ime for ime in self.order if ime in self.imes)
        if command == 'ime list -a -s':
            return '\n'.join(self.all_imes)
        if command in ('pm list packages -e', 'pm list packages -d'):
            on = command.endswith('-e')
            return '\n'.join(f'package:{p}' for p in sorted(self.all_packages) if (p in self.packages) == on)
        verb, _, name = command.rpartition(' ')
        if verb == 'ime disable':
            self.imes.discard(name)
        elif verb == 'ime enable':
            self.imes.add(name)
        elif verb == 'pm disable-user --user 0':
            self.packages.discard(name)
        elif verb == 'pm enable':
            self.packages.add(name)
        return ''

    def changes(self):
        return [c for c in self.sent if not c.startswith(READS)]


class FakeAdb:
    """A fake adb for Device itself: [answers] maps the arguments after "adb" to what adb does."""

    def __init__(self, answers):
        self.answers = answers
        self.calls = []

    def __call__(self, args, capture_output, timeout):
        self.calls.append(tuple(args[1:]))
        answer = self.answers[tuple(args[1:])]
        if isinstance(answer, Exception):
            raise answer
        return done(args, *answer)


DEVICES = 'List of devices attached\r\n'
GETPROP_EMU = ('-s', 'emulator-5554', 'shell', 'getprop')
SET_OURS = ('-s', 'emulator-5554', 'shell', f'ime set {ourkbd.IME}')


class DeviceTest(unittest.TestCase):
    def setUp(self):
        patch = mock.patch.dict(os.environ)
        patch.start()
        self.addCleanup(patch.stop)
        os.environ.pop('ANDROID_SERIAL', None)

    def test_the_only_device_attached_is_fixed_and_named_in_every_command(self):
        adb = FakeAdb({('devices',): (DEVICES + 'emulator-5554\tdevice\r\n',),
                       GETPROP_EMU: (fixture('ours_open', 'props.txt'),), SET_OURS: ('',)})
        device = ourkbd.Device(run=adb)
        self.assertEqual('emulator-5554', device.serial)
        device.change(f'ime set {ourkbd.IME}')
        self.assertEqual([('devices',), GETPROP_EMU, SET_OURS], adb.calls)

    def test_android_serial_names_the_device(self):
        os.environ['ANDROID_SERIAL'] = 'emulator-5556'
        adb = FakeAdb({})
        self.assertEqual('emulator-5556', ourkbd.Device(run=adb).serial)
        self.assertEqual([], adb.calls)

    def test_two_devices_and_none_are_refused(self):
        two = DEVICES + 'emulator-5554\tdevice\n192.0.2.7:5555\tdevice\n'
        with self.assertRaisesRegex(ourkbd.DeviceError, '2 devices attached'):
            ourkbd.Device(run=FakeAdb({('devices',): (two,)}))
        for listing in (DEVICES, DEVICES + 'emulator-5554\toffline\n', DEVICES + 'R5CT\tunauthorized\n'):
            with self.assertRaisesRegex(ourkbd.DeviceError, 'no device attached'):
                ourkbd.Device(run=FakeAdb({('devices',): (listing,)}))

    def test_a_device_gone_stops_a_change_and_nothing_goes_elsewhere(self):
        for adb_name in ('adb', 'adb.exe'):  # the Windows adb names itself adb.exe
            gone = ('', f"{adb_name}: device 'emulator-5554' not found", 1)
            adb = FakeAdb({GETPROP_EMU: (fixture('ours_open', 'props.txt'),), SET_OURS: gone})
            device = ourkbd.Device('emulator-5554', run=adb)
            device.require_emulator()
            with self.assertRaisesRegex(ourkbd.DeviceError, 'not found'):
                device.change(f'ime set {ourkbd.IME}')
            self.assertTrue(all(call[:2] == ('-s', 'emulator-5554') for call in adb.calls), adb.calls)

    def test_a_change_that_fails_on_the_device_is_an_error(self):
        failed = ('', 'java.lang.IllegalArgumentException: Unknown input method', 255)
        adb = FakeAdb({GETPROP_EMU: (fixture('ours_open', 'props.txt'),), SET_OURS: failed})
        with self.assertRaisesRegex(ourkbd.DeviceError, 'Unknown input method'):
            ourkbd.Device('emulator-5554', run=adb).change(f'ime set {ourkbd.IME}')

    def test_a_phone_gets_no_change(self):
        phone = ('-s', 'R5CT', 'shell', 'getprop')
        adb = FakeAdb({phone: (PHONE_PROPS,)})
        with self.assertRaises(ourkbd.NotAnEmulator):
            ourkbd.Device('R5CT', run=adb).change(f'ime set {ourkbd.IME}')
        self.assertEqual([phone], adb.calls)

    def test_a_command_failing_on_the_device_prints_nothing(self):
        pidof = ('-s', 'emulator-5554', 'shell', f'pidof {ourkbd.PACKAGE}')
        device = ourkbd.Device('emulator-5554', run=FakeAdb({pidof: ('', '', 1)}))
        self.assertEqual('', device.shell(f'pidof {ourkbd.PACKAGE}'))

    def test_no_adb_and_no_answer_are_device_errors(self):
        no_adb = ourkbd.Device('emulator-5554', run=FakeAdb({GETPROP_EMU: FileNotFoundError('adb')}))
        with self.assertRaisesRegex(ourkbd.DeviceError, 'no adb to run'):
            no_adb.shell('getprop')
        stuck = ourkbd.Device('emulator-5554', run=FakeAdb({GETPROP_EMU: subprocess.TimeoutExpired('adb', 60)}))
        with self.assertRaisesRegex(ourkbd.DeviceError, 'no answer in 60 s'):
            stuck.shell('getprop')


class ReadTest(unittest.TestCase):
    def test_the_keyboard_window_is_ours_when_ours_is_open(self):
        self.assertEqual(ourkbd.PACKAGE, ourkbd.window_owner(fixture('ours_open', 'window.txt')))

    def test_the_keyboard_window_of_another_keyboard_is_named(self):
        self.assertEqual(LATIN, ourkbd.window_owner(fixture('rival_open', 'window.txt')))
        self.assertEqual('com.google.android.gms', ourkbd.window_owner(fixture('fallback_open', 'window.txt')))

    def test_no_keyboard_window_is_none(self):
        self.assertIsNone(ourkbd.window_owner('WINDOW MANAGER WINDOWS (dumpsys window windows)\n'))

    def test_the_version_name_of_our_build(self):
        self.assertEqual('phone-d275bf61', ourkbd.version_name(fixture('ours_open', 'package.txt')))

    def test_a_package_not_installed_has_no_version(self):
        self.assertIsNone(ourkbd.version_name(fixture('absent_package.txt')))

    def test_open_and_closed(self):
        self.assertTrue(ourkbd.input_shown(fixture('ours_open', 'input_method.txt')))
        self.assertFalse(ourkbd.input_shown(fixture('ours_hidden', 'input_method.txt')))

    def test_the_emulator_is_one(self):
        self.assertTrue(ourkbd.is_emulator(fixture('ours_open', 'props.txt')))

    def test_a_phone_is_no_emulator(self):
        self.assertFalse(ourkbd.is_emulator(PHONE_PROPS))
        self.assertFalse(ourkbd.is_emulator(''))


class FaultsTest(unittest.TestCase):
    def faults(self, state, **kw):
        return ourkbd.faults(ourkbd.state(FakeDevice(state)), **kw)

    def test_ours_open_is_ours(self):
        self.assertEqual([], self.faults('ours_open', opened=True))
        self.assertEqual([], self.faults('ours_open', version='phone-d275bf61', opened=True))

    def test_ours_closed_is_ours_but_not_open(self):
        self.assertEqual([], self.faults('ours_hidden'))
        self.assertEqual(['our keyboard is not open on the screen'], self.faults('ours_hidden', opened=True))

    def test_another_build_of_ours_is_refused(self):
        self.assertEqual(['the build is phone-d275bf61, not 0.1.0-dev'], self.faults('ours_open', version='0.1.0-dev'))

    def test_the_google_keyboard_is_refused(self):
        wrong = self.faults('rival_open')
        self.assertIn('the chosen keyboard is com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME', wrong)
        self.assertIn('the keyboard window belongs to com.google.android.inputmethod.latin', wrong)

    def test_the_fallback_after_a_force_stop_is_refused(self):
        for state in ('ours_stopped', 'fallback_open'):
            wrong = self.faults(state, opened=True)
            self.assertIn(f'the chosen keyboard is {AUTOFILL}', wrong, state)
            self.assertIn('our keyboard is not open on the screen', wrong, state)

    def test_ours_not_installed_is_refused(self):
        s = dict(ourkbd.state(FakeDevice('ours_open')), version=None)
        self.assertEqual(['our keyboard is not installed'], ourkbd.faults(s))

    def test_check_raises_for_another_keyboard(self):
        with self.assertRaises(ourkbd.NotOurKeyboard):
            ourkbd.check(device=FakeDevice('rival_open'))
        self.assertEqual(fixture('ours_open', 'pid.txt'), ourkbd.check(opened=True, device=FakeDevice('ours_open'))['pid'])

    def test_isolation_names_every_other_keyboard_on(self):
        self.assertEqual([f'other keyboards are on: {AUTOFILL}, {VOICE}', f'other keyboard apps are on: {LATIN}'],
                         ourkbd.isolation(FakeDevice()))
        self.assertEqual([], ourkbd.isolation(FakeDevice(packages=(ourkbd.PACKAGE,), imes=(ourkbd.IME,))))

    def test_isolation_that_cannot_be_read_is_no_isolation(self):
        self.assertEqual(['our keyboard is not switched on', 'the apps switched on could not be read'],
                         ourkbd.isolation(FakeDevice(packages=(), imes=())))


def isolated(state='ours_open'):
    return FakeDevice(state, packages=(ourkbd.PACKAGE,), imes=(ourkbd.IME,))


class GuardedTest(unittest.TestCase):
    def test_a_run_on_ours_all_along_passes(self):
        with ourkbd.guarded(device=isolated()) as s:
            self.assertEqual('phone-d275bf61', s['version'])

    def test_a_run_that_ends_on_another_keyboard_is_refused(self):
        device = isolated()
        with self.assertRaises(ourkbd.NotOurKeyboard):
            with ourkbd.guarded(device=device):
                device.state = 'rival_open'

    def test_a_run_through_which_our_process_restarted_is_refused(self):
        device = isolated()
        with self.assertRaisesRegex(ourkbd.NotOurKeyboard, 'restarted'):
            with ourkbd.guarded(device=device):
                device.state = 'ours_restarted'

    def test_a_run_that_starts_on_another_keyboard_does_not_start(self):
        ran = []
        with self.assertRaises(ourkbd.NotOurKeyboard):
            with ourkbd.guarded(device=isolated('ours_stopped')):
                ran.append(True)
        self.assertEqual([], ran)

    def test_a_run_with_another_keyboard_on_does_not_start(self):
        ran = []
        with self.assertRaisesRegex(ourkbd.NotOurKeyboard, 'other keyboards are on'):
            with ourkbd.guarded(device=FakeDevice()):
                ran.append(True)
        self.assertEqual([], ran)

    def test_a_run_that_switches_another_keyboard_on_is_refused_though_ours_is_back(self):
        device = isolated()
        with self.assertRaisesRegex(ourkbd.NotOurKeyboard, 'other keyboards are on'):
            with ourkbd.guarded(device=device):
                device.imes.add(AUTOFILL)
                device.state = 'fallback_open'
                device.state = 'ours_open'

    def test_on_a_phone_isolation_can_be_left_out(self):
        with ourkbd.guarded(device=FakeDevice(getprop=PHONE_PROPS), isolated=False) as s:
            self.assertEqual('phone-d275bf61', s['version'])


class SettingsTest(unittest.TestCase):
    def test_ensure_switches_the_others_off_and_ours_on(self):
        device = FakeDevice('ours_open')
        ourkbd.ensure(device=device, wait=lambda s: None)
        self.assertEqual([
            f'pm disable-user --user 0 {LATIN}',
            f'ime disable {AUTOFILL}',
            f'ime disable {VOICE}',
            f'ime enable {ourkbd.IME}',
            f'ime set {ourkbd.IME}',
        ], device.changes())
        self.assertEqual([], ourkbd.isolation(device))

    def test_ensure_with_lists_it_cannot_read_switches_nothing_and_fails(self):
        for kw, command in (({'imes': ()}, 'ime list -s'), ({'packages': ()}, 'pm list packages -e')):
            device = FakeDevice('ours_open', **kw)
            with self.assertRaisesRegex(ourkbd.DeviceError, f'"{command}" listed nothing'):
                ourkbd.ensure(device=device, wait=lambda s: None)
            self.assertEqual([], device.changes(), kw)

    def test_ensure_fails_when_a_keyboard_stays_on(self):
        class Stubborn(FakeDevice):
            def answer(self, command):
                return '' if command == f'ime disable {VOICE}' else super().answer(command)
        with self.assertRaisesRegex(ourkbd.NotOurKeyboard, f'other keyboards are on: {VOICE}'):
            ourkbd.ensure(device=Stubborn('ours_open'), wait=lambda s: None)

    def test_ensure_refuses_a_phone_and_changes_nothing(self):
        device = FakeDevice('ours_open', getprop=PHONE_PROPS)
        with self.assertRaises(ourkbd.NotAnEmulator):
            ourkbd.ensure(device=device, wait=lambda s: None)
        self.assertEqual(['getprop'], device.sent)

    def test_restore_refuses_a_phone_and_changes_nothing(self):
        device = FakeDevice('ours_open', getprop=PHONE_PROPS)
        with self.assertRaises(ourkbd.NotAnEmulator):
            ourkbd.restore(device)
        self.assertEqual(['getprop'], device.sent)

    def test_restore_switches_every_keyboard_on(self):
        device = FakeDevice('ours_open', packages=(ourkbd.PACKAGE,), imes=(ourkbd.IME,))
        ourkbd.restore(device)
        self.assertEqual([
            f'pm enable {LATIN}',
            f'ime enable {VOICE}',
            f'ime enable {BRAILLE}',
            f'ime enable {AUTOFILL}',
        ], device.changes())


class CommandLineTest(unittest.TestCase):
    def run_main(self, argv, device):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = ourkbd.main(argv, device)
        return code, out.getvalue()

    def test_check_says_ours_with_exit_code_0(self):
        code, out = self.run_main(['check', '--open'], FakeDevice('ours_open'))
        self.assertEqual(0, code, out)
        self.assertIn('our keyboard: phone-d275bf61', out)

    def test_check_says_not_ours_with_exit_code_1(self):
        code, out = self.run_main(['check'], FakeDevice('rival_open'))
        self.assertEqual(1, code, out)
        self.assertIn('NOT OUR KEYBOARD', out)
        code, out = self.run_main(['check', '--open', '--isolated'], FakeDevice('ours_open'))
        self.assertEqual(1, code, out)

    def test_ensure_on_a_phone_is_refused_with_exit_code_2(self):
        device = FakeDevice('ours_open', getprop=PHONE_PROPS)
        code, out = self.run_main(['ensure'], device)
        self.assertEqual(2, code, out)
        self.assertIn('REFUSED', out)
        self.assertEqual([], device.changes())

    def test_no_adb_and_no_device_end_with_exit_code_2(self):
        out = io.StringIO()
        for answer in (FileNotFoundError('adb'), subprocess.TimeoutExpired('adb', 60), (DEVICES,)):
            with mock.patch.dict(os.environ), mock.patch.object(subprocess, 'run', FakeAdb({('devices',): answer})):
                os.environ.pop('ANDROID_SERIAL', None)
                with contextlib.redirect_stdout(out):
                    code = ourkbd.main(['check'])
            self.assertEqual(2, code, out.getvalue())
        self.assertIn('no adb to run', out.getvalue())
        self.assertIn('no answer in 60 s', out.getvalue())
        self.assertIn('no device attached', out.getvalue())


if __name__ == '__main__':
    unittest.main()
