"""Checks that the parts of a split unit test run (ci.yml, -PtestPart) ran every test exactly once.

  python3 tools/check_test_parts.py <folder of the list> <folder of part 1> <folder of part 2> ...

The list is an unsplit run with Gradle's --test-dry-run: it runs nothing and reports every test that a
whole run would take. All folders hold Gradle's JUnit XML reports (looked for in subfolders too).
"""
import sys
import xml.etree.ElementTree as ElementTree
from collections import Counter
from pathlib import Path


class Run:
    def __init__(self, folder):
        self.name = Path(folder).name
        self.tests = Counter()  # (class, test) -> how often
        self.seconds = Counter()  # class -> seconds
        self.skipped = 0
        self.failed = 0
        for file in sorted(Path(folder).rglob("TEST-*.xml")):
            suite = ElementTree.parse(file).getroot()
            name = suite.get("name")
            self.seconds[name] += float(suite.get("time", 0))
            self.skipped += int(suite.get("skipped", 0))
            self.failed += int(suite.get("failures", 0)) + int(suite.get("errors", 0))
            for case in suite.iter("testcase"):
                self.tests[name, case.get("name")] += 1

    @property
    def classes(self):
        return {name for name, _ in self.tests}


def problems(expected, parts):
    """What is wrong, one line each; empty when the parts are the whole run, each test once."""
    found = []
    if not expected.tests:
        found.append("the list of all tests is empty")
    if not parts:
        found.append("there are no parts")
    for part in parts:
        if not part.tests:
            found.append(f"{part.name} ran no test")
        if part.failed:
            found.append(f"{part.name} has {part.failed} failed tests")
    ran = sum((part.tests for part in parts), Counter())
    where = {}
    for part in parts:
        for name in part.classes:
            where.setdefault(name, []).append(part.name)
    doubled = {name for name, names in where.items() if len(names) > 1}
    missing = expected.classes - set(where)
    found += [f"class in more than one part: {name} ({', '.join(where[name])})" for name in sorted(doubled)]
    found += [f"class in no part: {name}" for name in sorted(missing)]
    for test in sorted(set(expected.tests) | set(ran)):
        name, method = test
        if name not in doubled | missing and ran[test] != expected.tests[test]:
            found.append(f"ran {ran[test]} times, not {expected.tests[test]}: {name} > {method}")
    return found


def main(arguments):
    if len(arguments) < 2:
        sys.exit(__doc__)
    expected, *parts = [Run(folder) for folder in arguments]
    for part in parts:
        slowest = ", ".join(f"{name.rsplit('.', 1)[-1]} {seconds:.0f} s" for name, seconds in part.seconds.most_common(4))
        print(f"{part.name}: {len(part.classes)} classes, {part.tests.total()} tests, {part.skipped} skipped, "
              f"{sum(part.seconds.values()) / 60:.1f} minutes; slowest: {slowest}")
    print(f"All parts: {sum(len(part.classes) for part in parts)} classes, {sum(part.tests.total() for part in parts)} "
          f"tests, {sum(part.skipped for part in parts)} skipped")
    print(f"An unsplit run: {len(expected.classes)} classes, {expected.tests.total()} tests")
    found = problems(expected, parts)
    for line in found[:50]:
        print(f"::error::{line}")
    if len(found) > 50:
        print(f"::error::and {len(found) - 50} more")
    if found:
        return 1
    print("Every test ran exactly once.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
