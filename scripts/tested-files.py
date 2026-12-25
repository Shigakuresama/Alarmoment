#!/usr/bin/env python3
"""Print a name for the exact files that the phone tests depend on.

Two commits with the same name hold the same app, phone tests and scripts. CI saves a marker with this
name when every part has passed. It skips the parts when it finds one: after a merge whose pull request
passed, or when only documents, the iPhone app, the server or the unit tests have changed.

  tested-files.py                 the name for the last commit
  tested-files.py --list          the files it covers
"""

from hashlib import sha256
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parent.parent

# None of these is in the test app or runs in a phone test. When in doubt, leave a folder out of this
# list: the tests then run once more than they had to.
UNRELATED = (
    ".claude/",
    ".github/ISSUE_TEMPLATE/",
    ".github/workflows/preview.yml",
    "app/src/test/",
    "docs/",
    "ios/",
    "scripts/qa.py",
    "server/",
)
# The app shows these documents offline.
IN_THE_APP = ("server/legal/",)


def covered(path):
    if path.startswith(IN_THE_APP):
        return True
    return not path.startswith(UNRELATED) and not (path.endswith(".md") and "/" not in path)


def main():
    listed = subprocess.run(["git", "ls-tree", "-r", "-z", "HEAD"], cwd=ROOT, capture_output=True, check=True)
    entries = [entry for entry in listed.stdout.decode().split("\0") if entry]
    entries = [entry for entry in entries if covered(entry.split("\t", 1)[1])]
    if sys.argv[1:] == ["--list"]:
        print("\n".join(entry.split("\t", 1)[1] for entry in entries))
    elif sys.argv[1:]:
        sys.exit(__doc__)
    else:
        print(sha256("\0".join(entries).encode()).hexdigest()[:40])


if __name__ == "__main__":
    main()
