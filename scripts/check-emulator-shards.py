"""Fail unless every emulator test case runs in exactly one CI shard.

scripts/emulator-check.sh groups its run_cases lines into segment_<name> functions. The CI matrix
in .github/workflows/android.yml runs one shard per job. This check fails when a run_cases line sits
outside a segment, a segment is in no shard or in two, a shard lists segments out of their original
order, or the workflow matrix and the shard list disagree. It also checks the named methods against
the Kotlin @Test inventory, including opt-in upgrade cases. With --list it prints each shard's tests.
"""

from pathlib import Path
import re
import shlex
import sys

ROOT = Path(__file__).resolve().parent.parent
SCRIPT = ROOT / "scripts/emulator-check.sh"
WORKFLOW = ROOT / ".github/workflows/android.yml"
# The QR camera segments. "--challenges" runs them, and a shard names them "challenges".
CHALLENGES = ("qr", "live")
TEST_DIR = ROOT / "app/src/androidTest/java/app/bridgealarm"

# Only methods that cannot run with the offline APK and fixtures. Never exempt a whole class:
# a new method needs a run_cases entry or a specific reason here. Obsolete exceptions fail CI.
OFFLINE_EXCEPTIONS = {
    # Hosted service and synthetic accounts on multiple devices.
    "GroupFlowsTest": """
        account bothScheduled checkReadOnly friendAccept friendReply friendRequest
        friendRingAndVerify fromIPhone groupEnded helperNumber invite join leaveWhileOffline
        memberAdds moveDaily muteAndRestore observeMinute receivedCalendar removalSynced
        removedFromIPhone repeatOverview rights share skipDate stayGoneAfterRestart testMinute
        twoTimeZones
    """.split(),
    "HostedTeamTest": """
        acceptAndArm closeDisposableOrganizer expandExistingSchedule inviteAndSchedule
        leaveOnlyThisPhone organizerEndedGroup restoreOnCleanInstallation ringIndependently
        storePersonalExample verifyEveryPhone
    """.split(),
    # These assert that a sharing origin is pinned. build-apks explicitly clears it.
    "FamilyModeTest": [
        "familySwitchRequiresThePhoneOwnerToReopenTheGate",
        "skippedAndUnderageUsersGetPersonalAlarmsOnAConnectedBuild",
    ],
    # Older 0.4.4 fixture. The optional Beta 10 pair is already named in segment_setup.
    "BetaUpgradeTest": ["seedPrevious", "verifyMigrated"],
}


def strip_kotlin_trivia(source):
    """Replace Kotlin comments (including nested block comments) and string/char literals with spaces."""
    out = []
    i, n = 0, len(source)

    def blank(ch):
        out.append("\n" if ch == "\n" else " ")

    def skip_block_comment(pos):
        depth = 1
        out.extend("  ")
        pos += 2
        while pos < n and depth > 0:
            if source.startswith("/*", pos):
                depth += 1
                out.extend("  ")
                pos += 2
            elif source.startswith("*/", pos):
                depth -= 1
                out.extend("  ")
                pos += 2
            else:
                blank(source[pos])
                pos += 1
        return pos

    def skip_char(pos):
        out.append(" ")
        pos += 1
        while pos < n:
            ch = source[pos]
            if ch == "\\" and pos + 1 < n:
                blank(ch)
                blank(source[pos + 1])
                pos += 2
            elif ch == "'":
                out.append(" ")
                return pos + 1
            else:
                blank(ch)
                pos += 1
        return pos

    def skip_template(pos):
        # Consume "${...}" while tracking nested strings, raw strings, char literals, and comments.
        out.extend("  ")
        pos += 2
        depth = 1
        while pos < n and depth > 0:
            if source.startswith('"""', pos):
                pos = skip_raw_string(pos)
            elif source[pos] == '"':
                pos = skip_string(pos)
            elif source[pos] == "'":
                pos = skip_char(pos)
            elif source[pos] == "{":
                depth += 1
                out.append(" ")
                pos += 1
            elif source[pos] == "}":
                depth -= 1
                out.append(" ")
                pos += 1
            elif source.startswith("/*", pos):
                pos = skip_block_comment(pos)
            elif source.startswith("//", pos):
                while pos < n and source[pos] != "\n":
                    out.append(" ")
                    pos += 1
            else:
                blank(source[pos])
                pos += 1
        return pos

    def skip_raw_string(pos):
        out.extend("   ")
        pos += 3
        while pos < n:
            if source.startswith('"""', pos):
                out.extend("   ")
                return pos + 3
            elif source.startswith("${", pos):
                pos = skip_template(pos)
            else:
                blank(source[pos])
                pos += 1
        return pos

    def skip_string(pos):
        out.append(" ")
        pos += 1
        while pos < n:
            ch = source[pos]
            if ch == "\\" and pos + 1 < n:
                blank(ch)
                blank(source[pos + 1])
                pos += 2
            elif source.startswith("${", pos):
                pos = skip_template(pos)
            elif ch == '"':
                out.append(" ")
                return pos + 1
            else:
                blank(ch)
                pos += 1
        return pos

    while i < n:
        if source.startswith("//", i):
            while i < n and source[i] != "\n":
                out.append(" ")
                i += 1
        elif source.startswith("/*", i):
            i = skip_block_comment(i)
        elif source.startswith('"""', i):
            i = skip_raw_string(i)
        elif source[i] == '"':
            i = skip_string(i)
        elif source[i] == "'":
            i = skip_char(i)
        else:
            out.append(source[i])
            i += 1
    return "".join(out)


def skip_balanced(text, pos, open_ch, close_ch):
    if pos >= len(text) or text[pos] != open_ch:
        return pos
    depth = 1
    pos += 1
    while pos < len(text) and depth > 0:
        if text[pos] == open_ch:
            depth += 1
        elif text[pos] == close_ch:
            depth -= 1
        pos += 1
    return pos


def skip_annotations(text, pos):
    """Advance past Kotlin annotations (including use-site targets, generics, and nested parens)."""
    n = len(text)
    while True:
        while pos < n and text[pos].isspace():
            pos += 1
        if pos >= n or text[pos] != "@":
            return pos
        pos += 1
        while pos < n and (text[pos].isalnum() or text[pos] in "._:"):
            pos += 1
        if pos < n and text[pos] == "<":
            pos = skip_balanced(text, pos, "<", ">")
        while pos < n and text[pos].isspace():
            pos += 1
        if pos < n and text[pos] == "(":
            pos = skip_balanced(text, pos, "(", ")")


def test_methods(directory):
    """Read the project's top-level test classes (some files contain more than one)."""
    methods = set()
    token_re = re.compile(
        r"\{|\}|@(?:org\.junit\.)?Test\b|\bclass\s+(\w+)"
    )
    fun_re = re.compile(r"(?:(?:public|open|final|override)\s+)*fun\s+(\w+)\s*\(")
    for path in sorted(directory.rglob("*.kt")):
        if path.parent != directory:
            raise SystemExit(
                f"Subpackage test file not supported by flat runner: {path.relative_to(directory)}"
            )
        source = strip_kotlin_trivia(path.read_text())
        suite = None
        depth = 0
        pos = 0
        n = len(source)
        while pos < n:
            match = token_re.search(source, pos)
            if not match:
                break
            tok = match.group(0)
            if tok == "{":
                depth += 1
                pos = match.end()
            elif tok == "}":
                depth = max(0, depth - 1)
                if depth == 0:
                    suite = None
                pos = match.end()
            elif match.group(1):
                # Only top-level class declarations define test suites; ignore nested helpers.
                if depth == 0:
                    suite = match.group(1)
                pos = match.end()
            else:
                after = skip_annotations(source, match.start())
                while after < n and source[after].isspace():
                    after += 1
                fun_match = fun_re.match(source, after)
                if not suite or not fun_match:
                    line = source.count("\n", 0, match.start()) + 1
                    raise SystemExit(f"{path.name}:{line}: cannot identify @Test class and method")
                methods.add(f"{suite}#{fun_match.group(1)}")
                pos = match.end()
    return methods


def logical_lines(text):
    """Join backslash continuations, keeping the first physical line number."""
    lines, pending, start = [], "", 0
    for number, line in enumerate(text.splitlines(), 1):
        if not pending:
            start = number
        if line.endswith("\\"):
            pending += line[:-1] + " "
            continue
        lines.append((start, pending + line))
        pending = ""
    if pending:
        lines.append((start, pending))
    return lines


def parse(text):
    lines = logical_lines(text)
    order = None
    shards = None
    segments = {}
    current = None
    loops = {}
    cases = []
    collecting = None
    for number, line in lines:
        stripped = line.strip()
        if stripped.startswith("#"):
            continue
        if collecting is not None:
            if stripped == ")":
                shards = collecting
                collecting = None
            else:
                collecting.append(shlex.split(stripped)[0] if stripped else "")
            continue
        if stripped == "shards=(":
            collecting = []
            continue
        match = re.fullmatch(r"order=\((.*)\)", stripped)
        if match:
            order = match.group(1).split()
            continue
        match = re.fullmatch(r"segment_(\w+)\(\) \{", line)
        if match:
            current = match.group(1)
            if current in segments:
                raise SystemExit(f"Segment {current} is defined twice")
            segments[current] = []
            continue
        if line == "}":
            current = None
            continue
        match = re.search(r"\bfor (\w+) in ([^;]*); do", stripped)
        if match:
            loops[match.group(1)] = match.group(2).split()
        if re.match(r"(.*(?:[;&|]|\b(?:then|do|else)) +)?run_cases ", stripped) and not stripped.startswith("run_cases()"):
            words = shlex.split(stripped[stripped.index("run_cases ") :].split(";")[0])
            suite, names = words[1], words[2:]
            expanded = []
            for name in names:
                var = re.fullmatch(r"\$\{?(\w+)\}?", name)
                expanded += loops[var.group(1)] if var else [name]
            if current is None:
                raise SystemExit(f"emulator-check.sh:{number}: run_cases outside a segment_ function")
            segments[current].append((suite, expanded))
            cases.append((number, current, suite, expanded))
    if order is None or shards is None:
        raise SystemExit("emulator-check.sh must define order=(...) and shards=( ... )")
    return order, shards, segments, cases


def check(text, workflow):
    order, shards, segments, cases = parse(text)
    problems = []
    for name in order + list(CHALLENGES):
        if name not in segments:
            problems.append(f"Segment {name} has no segment_{name} function")
        elif not segments[name]:
            problems.append(f"Segment {name} runs no tests")
    for name in segments:
        if name not in order and name not in CHALLENGES:
            problems.append(f"segment_{name} is not in order=(...) and never runs")
    if shards[:1] != [""]:
        problems.append('The first shards entry must be "" so shard numbers start at 1')
    seen = {}
    for number, entry in enumerate(shards[1:], 1):
        names = entry.split()
        if not names:
            problems.append(f"Shard {number} is empty")
        if "challenges" in names and len(names) != 1:
            problems.append(f"Shard {number} must run challenges on its own QR camera device")
        for name in names:
            if name not in order and name != "challenges":
                problems.append(f"Shard {number} names unknown segment {name}")
            if name in seen:
                problems.append(f"{name} is in shards {seen[name]} and {number}")
            seen.setdefault(name, number)
        device = [n for n in names if n in order]
        if device != sorted(device, key=order.index):
            problems.append(f"Shard {number} must keep its segments in their original order")
    for name in order + ["challenges"]:
        if name not in seen:
            problems.append(f"{name} is not assigned to any shard")
    matrix = re.search(r"^\s*shard: \[([0-9, ]+)\]\s*$", workflow, re.MULTILINE)
    expected = list(range(1, len(shards)))
    if not matrix or [int(n) for n in matrix.group(1).split(",")] != expected:
        problems.append(f"The workflow matrix must be exactly shard: {expected}")
    total = sum(len(names) for *_, names in cases)
    declared = test_methods(TEST_DIR)
    named = {f"{suite}#{name}" for _, _, suite, names in cases for name in names}
    exceptions = {f"{suite}#{name}" for suite, names in OFFLINE_EXCEPTIONS.items() for name in names}
    for version in range(1, 14):
        if f"AllMigrationsTest#schema{version}" not in named:
            problems.append(f"Missing Room upgrade coverage from schema {version}")
    for test in sorted(declared - named - exceptions):
        problems.append(f"Missing run_cases in emulator-check.sh for @Test {test}")
    for test in sorted(exceptions - declared):
        problems.append(f"Stale OFFLINE_EXCEPTIONS entry: {test}")
    for test in sorted(exceptions & named):
        problems.append(f"Remove scheduled @Test from OFFLINE_EXCEPTIONS: {test}")
    for test in sorted(named - declared):
        problems.append(f"Unknown @Test in emulator-check.sh: {test}")
    if problems:
        raise SystemExit("\n".join(problems))
    print(f"{len(declared)} @Test methods: {len(named)} named, {len(exceptions)} offline exceptions, 0 uncovered.")
    return shards, segments, total


def main():
    shards, segments, total = check(SCRIPT.read_text(), WORKFLOW.read_text())
    if "--list" in sys.argv[1:]:
        for number, entry in enumerate(shards[1:], 1):
            print(f"Shard {number}:")
            for name in entry.split():
                for segment in CHALLENGES if name == "challenges" else [name]:
                    for suite, names in segments[segment]:
                        print(f"  {segment}: {suite} {' '.join(names)}")
    print(f"{total} emulator test cases, each in exactly one of {len(shards) - 1} shards.")


if __name__ == "__main__":
    main()
