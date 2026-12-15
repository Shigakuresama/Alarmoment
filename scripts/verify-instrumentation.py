"""Fail closed on missing, ignored, repeated and failed Android instrumentation cases."""

from collections import Counter
from pathlib import Path
import re
import sys


def verify(output, suite, expected):
    results = Counter()
    current = {}
    for line in output.splitlines():
        if line.startswith("INSTRUMENTATION_STATUS: "):
            key, _, value = line.split(": ", 1)[1].partition("=")
            current[key] = value
        elif line.startswith("INSTRUMENTATION_STATUS_CODE: "):
            status = int(line.split(": ", 1)[1])
            if status not in (0, 1):
                raise ValueError(f"A test failed or was skipped: {current.get('test')}")
            if current.get("class") != f"app.bridgealarm.{suite}":
                raise ValueError("Unexpected or missing test class")
            results[current["test"], status] += 1
            current = {}
    if not expected or results != Counter((case, code) for case in expected for code in (0, 1)):
        raise ValueError(f"Expected {expected}. Received {results}")
    count = len(expected)
    if not re.search(rf"^OK \({count} tests?\)$", output, re.MULTILINE):
        raise ValueError("Missing JUnit success count")
    if not output.rstrip().endswith("INSTRUMENTATION_CODE: -1"):
        raise ValueError("Android runner did not finish")


if __name__ == "__main__":
    log, suite, *names = sys.argv[1:]
    verify(Path(log).read_text(), suite, names)
    print(f"Passed {len(names)} in {suite} — {', '.join(names)}")
