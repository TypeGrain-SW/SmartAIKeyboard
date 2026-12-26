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
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import ourkbd  # noqa: E402

FIXTURES = os.path.join(HERE, 'fixtures')

# What a phone's getprop says about itself: no qemu, its own hardware.
PHONE_PROPS = '[ro.build.characteristics]: [nosdcard]\n[ro.hardware]: [qcom]\n[ro.product.model]: [Pixel 8]\n'

# What only reads the device; any other command changes something.
READS = ('getprop', 'settings get ', 'dumpsys ', 'pidof ', 'pm list packages', 'ime list')


def fixture(*path):
    with open(os.path.join(FIXTURES, *path), encoding='utf-8') as f:
        return f.read().strip()


class FakeDevice:
    """Answers each command with the fixtures of [state]; records every command it was sent."""

    def __init__(self, state='ours_open', getprop=None, packages=''):
        self.serial = 'fake'
        self.state = state
        self.getprop = getprop if getprop is not None else fixture('ours_open', 'props.txt')
        self.packages = packages
        self.sent = []

    def shell(self, command):
        self.sent.append(command)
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
            return fixture('ime_list_enabled.txt')
        if command == 'ime list -a -s':
            return fixture('ime_list_all.txt')
        if command.startswith('pm list packages'):
            return self.packages
        return ''

    def changes(self):
        return [c for c in self.sent if not c.startswith(READS)]


class ReadTest(unittest.TestCase):
    def test_the_keyboard_window_is_ours_when_ours_is_open(self):
        self.assertEqual(ourkbd.PACKAGE, ourkbd.window_owner(fixture('ours_open', 'window.txt')))

    def test_the_keyboard_window_of_another_keyboard_is_named(self):
        self.assertEqual('com.google.android.inputmethod.latin', ourkbd.window_owner(fixture('rival_open', 'window.txt')))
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
            self.assertIn('the chosen keyboard is com.google.android.gms/.autofill.service.AutofillInputMethodServiceProxy', wrong, state)
            self.assertIn('our keyboard is not open on the screen', wrong, state)

    def test_ours_not_installed_is_refused(self):
        s = dict(ourkbd.state(FakeDevice('ours_open')), version=None)
        self.assertEqual(['our keyboard is not installed'], ourkbd.faults(s))

    def test_check_raises_for_another_keyboard(self):
        with self.assertRaises(ourkbd.NotOurKeyboard):
            ourkbd.check(device=FakeDevice('rival_open'))
        self.assertEqual(fixture('ours_open', 'pid.txt'), ourkbd.check(opened=True, device=FakeDevice('ours_open'))['pid'])


class GuardedTest(unittest.TestCase):
    def test_a_run_on_ours_all_along_passes(self):
        device = FakeDevice('ours_open')
        with ourkbd.guarded(device=device) as s:
            self.assertEqual('phone-d275bf61', s['version'])

    def test_a_run_that_ends_on_another_keyboard_is_refused(self):
        device = FakeDevice('ours_open')
        with self.assertRaises(ourkbd.NotOurKeyboard):
            with ourkbd.guarded(device=device):
                device.state = 'rival_open'

    def test_a_run_through_which_our_process_restarted_is_refused(self):
        device = FakeDevice('ours_open')
        with self.assertRaisesRegex(ourkbd.NotOurKeyboard, 'restarted'):
            with ourkbd.guarded(device=device):
                device.state = 'ours_restarted'

    def test_a_run_that_starts_on_another_keyboard_does_not_start(self):
        ran = []
        with self.assertRaises(ourkbd.NotOurKeyboard):
            with ourkbd.guarded(device=FakeDevice('ours_stopped')):
                ran.append(True)
        self.assertEqual([], ran)


class SettingsTest(unittest.TestCase):
    def test_ensure_switches_the_others_off_and_ours_on(self):
        device = FakeDevice('ours_open', packages='package:com.typegrain.keyboard\npackage:com.google.android.inputmethod.latin\n')
        ourkbd.ensure(device=device, wait=lambda s: None)
        self.assertEqual([
            'pm disable-user --user 0 com.google.android.inputmethod.latin',
            'ime disable com.google.android.gms/.autofill.service.AutofillInputMethodServiceProxy',
            'ime disable com.google.android.tts/com.google.android.apps.speech.tts.googletts.settings.asr.voiceime.VoiceInputMethodService',
            f'ime enable {ourkbd.IME}',
            f'ime set {ourkbd.IME}',
        ], device.changes())

    def test_ensure_refuses_a_phone_and_changes_nothing(self):
        device = FakeDevice('ours_open', getprop=PHONE_PROPS, packages='package:com.google.android.inputmethod.latin\n')
        with self.assertRaises(ourkbd.NotAnEmulator):
            ourkbd.ensure(device=device, wait=lambda s: None)
        self.assertEqual(['getprop'], device.sent)

    def test_restore_refuses_a_phone_and_changes_nothing(self):
        device = FakeDevice('ours_open', getprop=PHONE_PROPS, packages='package:com.google.android.inputmethod.latin\n')
        with self.assertRaises(ourkbd.NotAnEmulator):
            ourkbd.restore(device)
        self.assertEqual(['getprop'], device.sent)

    def test_restore_switches_the_others_on_again(self):
        device = FakeDevice('ours_open', packages='package:com.google.android.inputmethod.latin\n')
        ourkbd.restore(device)
        self.assertEqual([
            'pm enable com.google.android.inputmethod.latin',
            'ime enable com.google.android.tts/com.google.android.apps.speech.tts.googletts.settings.asr.voiceime.VoiceInputMethodService',
            'ime enable com.google.android.marvin.talkback/com.google.android.accessibility.brailleime.BrailleIme',
            'ime enable com.google.android.gms/.autofill.service.AutofillInputMethodServiceProxy',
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

    def test_ensure_on_a_phone_is_refused_with_exit_code_2(self):
        device = FakeDevice('ours_open', getprop=PHONE_PROPS)
        code, out = self.run_main(['ensure'], device)
        self.assertEqual(2, code, out)
        self.assertIn('REFUSED', out)
        self.assertEqual([], device.changes())


if __name__ == '__main__':
    unittest.main()
