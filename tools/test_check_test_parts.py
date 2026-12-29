"""Self-test of check_test_parts.py: it must notice a test that no part ran, or two did."""
import contextlib
import io
import tempfile
import unittest
from pathlib import Path

import check_test_parts


class CheckTestPartsTest(unittest.TestCase):
    ALL = {"a.One": ["x", "y"], "a.Two": ["x"], "b.Three": ["p[0]", "p[1]"]}

    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)

    def report(self, name, classes, failures=0):
        folder = self.root / name / "test-results"
        folder.mkdir(parents=True)
        for suite, tests in classes.items():
            cases = "".join(f'<testcase name="{test}" classname="{suite}" time="1"/>' for test in tests)
            (folder / f"TEST-{suite}.xml").write_text(
                f'<testsuite name="{suite}" tests="{len(tests)}" skipped="0" failures="{failures}" errors="0" '
                f'time="{len(tests)}">{cases}</testsuite>', encoding="utf-8")
        return str(self.root / name)

    def check(self, *parts, expected=None, failures=0):
        folders = [self.report("list", self.ALL if expected is None else expected)]
        folders += [self.report(f"part-{number}", part, failures) for number, part in enumerate(parts, 1)]
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            code = check_test_parts.main(folders)
        return code, output.getvalue()

    def only(self, *names):
        return {name: self.ALL[name] for name in names}

    def test_every_test_once(self):
        code, output = self.check(self.only("a.One"), self.only("a.Two", "b.Three"))
        self.assertEqual(0, code, output)
        self.assertIn("All parts: 3 classes, 5 tests", output)

    def test_missing_class(self):
        code, output = self.check(self.only("a.One"), self.only("b.Three"))
        self.assertEqual(1, code)
        self.assertIn("class in no part: a.Two", output)

    def test_doubled_class(self):
        code, output = self.check(self.only("a.One", "a.Two"), self.only("a.Two", "b.Three"))
        self.assertEqual(1, code)
        self.assertIn("class in more than one part: a.Two (part-1, part-2)", output)

    def test_missing_test_of_a_class(self):
        code, output = self.check({"a.One": ["x"]}, self.only("a.Two", "b.Three"))
        self.assertEqual(1, code)
        self.assertIn("ran 0 times, not 1: a.One > y", output)

    def test_test_that_is_not_in_the_list(self):
        code, output = self.check(self.only("a.One"), self.only("a.Two", "b.Three") | {"c.Four": ["x"]})
        self.assertEqual(1, code)
        self.assertIn("ran 1 times, not 0: c.Four > x", output)

    def test_empty_part_and_empty_list(self):
        code, output = self.check(self.ALL, {})
        self.assertEqual(1, code)
        self.assertIn("part-2 ran no test", output)

    def test_nothing_at_all(self):
        code, output = self.check({}, expected={})
        self.assertEqual(1, code)
        self.assertIn("the list of all tests is empty", output)

    def test_failed_test(self):
        code, output = self.check(self.ALL, failures=1)
        self.assertEqual(1, code)
        self.assertIn("failed tests", output)


if __name__ == "__main__":
    unittest.main()
