#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Writes the GitHub release notes for one version (used by .github/workflows/release.yml).

Usage: release_notes.py CHANGELOG.md <version> <notes.md to write> [<file>.sha256]

The notes are the CHANGELOG.md section whose heading is "## [<version>]" (anything may follow, usually " - <date>").
If there is none, the "## [Unreleased]" section is used with a warning, so a forgotten rename does not block the
release. The SHA-256 of the jar is appended when a .sha256 file (sha256sum format) is given. Warnings and errors
are printed to stdout as GitHub workflow commands, so they show up as annotations.
"""

import re
import sys
from pathlib import Path


def section(lines, title):
    """Body lines of the level-2 section "## [title]...", or None when there is no such heading."""
    head = re.compile(r"^##\s+\[" + re.escape(title) + r"\]")
    body = None
    for line in lines:
        if line.startswith("## "):
            if body is not None:
                break
            if head.match(line):
                body = []
            continue
        if body is not None:
            body.append(line)
    if body is None:
        return None
    # No link reference definitions ("[1.0.0]: https://...") and no surrounding blank lines.
    body = [l for l in body if not re.match(r"^\[[^\]]+\]:\s", l)]
    while body and not body[0].strip():
        body.pop(0)
    while body and not body[-1].strip():
        body.pop()
    return body


def main(argv):
    if len(argv) not in (4, 5):
        print(__doc__.strip(), file=sys.stderr)
        return 2
    changelog, version, target = Path(argv[1]), argv[2], Path(argv[3])
    lines = changelog.read_text(encoding="utf-8").splitlines()
    body = section(lines, version)
    if body is None:
        print(f"::warning::{changelog} has no '## [{version}]' section; using '## [Unreleased]'")
        body = section(lines, "Unreleased")
    if not body:
        print(f"::warning::{changelog} has no notes for {version}")
        body = [f"See {changelog.name} for the changes in this version."]
    out = list(body)
    if len(argv) == 5:
        digest, _, name = Path(argv[4]).read_text(encoding="utf-8").strip().partition("  ")
        if not re.fullmatch(r"[0-9a-f]{64}", digest) or not name:
            print(f"::error::{argv[4]} is not a sha256sum line")
            return 1
        out += ["", "### Checksum", "", f"SHA-256 of `{name}`:", "", "```", digest, "```", "",
                f"Check a download with `sha256sum -c {name}.sha256` (the `.sha256` file is attached below)."]
    target.write_text("\n".join(out) + "\n", encoding="utf-8")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
