#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Prints a Markdown summary of JUnit XML results (used by .github/workflows/build.yml for the job summary).

Usage: test_summary.py <directory with TEST-*.xml>
"""

import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def main(argv):
    if len(argv) != 2:
        print(__doc__.strip(), file=sys.stderr)
        return 2
    files = sorted(Path(argv[1]).glob("*.xml"))
    if not files:
        print("No unit test results (the build stopped before the tests ran).")
        return 0
    total = failed = skipped = 0
    failures = []
    for f in files:
        root = ET.parse(f).getroot()
        for case in root.iter("testcase"):
            total += 1
            name = f"{case.get('classname', '?')} > {case.get('name', '?')}"
            if case.find("failure") is not None or case.find("error") is not None:
                failed += 1
                failures.append(name)
            elif case.find("skipped") is not None:
                skipped += 1
    passed = total - failed - skipped
    print(f"**Unit tests:** {passed} passed, {failed} failed, {skipped} skipped ({total} total)")
    if failures:
        print()
        for name in failures[:50]:
            print(f"- {name}")
        if len(failures) > 50:
            print(f"- ... and {len(failures) - 50} more")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
