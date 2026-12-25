#!/usr/bin/env python3
"""The short way to check a change on this computer.

  qa.py quick               unit tests, lint, and whether every phone test is registered
  qa.py test T U#m ...      build, then run these phone tests on silent phones that stay on
  qa.py affected [--run]    the phone tests that mention what this branch changed
  qa.py all [N]             every part GitHub runs, N phones at a time (default 4)
  qa.py stop                turn off the phones that "test" left on

The phones are disposable emulators with invented data. Nothing here touches a connected phone.
They run Android 16. ALARMOMENT_ANDROID=37.0 in front of "test" or "all" uses Android 17.
"""

from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from contextlib import contextmanager
from pathlib import Path
import fcntl
import os
import re
import shutil
import subprocess
import sys
import tempfile
import threading
import time

ROOT = Path(__file__).resolve().parent.parent
MAIN = "app/src/main/java/app/bridgealarm/"
TESTS = ROOT / "app/src/androidTest/java/app/bridgealarm"
PASSED = ROOT / "app/build/qa-passed"
LOGS = ROOT / "app/build/reports/qa"
WARM_PORTS = ["5580", "5582", "5586"]
CAMERA_PORT = "5584"
# 5594 belongs to another session, and 5600 is for a phone that someone started by hand.
PORTS = [str(port) for port in range(5560, 5580, 2)]
# Seconds between the starts of two phones. See wait_to_start.
APART = 20
starting = threading.Lock()
last_start = 0.0


def environment():
    out = subprocess.run(
        ["bash", "-c", "source scripts/env.sh && env -0"], cwd=ROOT, capture_output=True, check=True
    ).stdout.decode()
    return dict(entry.split("=", 1) for entry in out.split("\0") if "=" in entry)


def git(*args, **more):
    return subprocess.run(["git", *args], cwd=ROOT, capture_output=True, text=True, check=True, **more).stdout


def gradle(*tasks):
    began = time.time()
    done = subprocess.run(["./gradlew", "--console=plain", "-q", *tasks], cwd=ROOT, env=environment())
    print(f"{'Done' if done.returncode == 0 else 'FAILED'} in {time.time() - began:.0f} s: {' '.join(tasks)}", flush=True)
    return done.returncode == 0


def build_phone_apps():
    # A blank origin keeps the invented data off the real service.
    return gradle("-PalarmomentOrigin=", ":app:assembleDebug", ":app:assembleDebugAndroidTest")


@contextmanager
def snapshot():
    """A copy of what the phones need, so the code can change and build again while they work."""
    folder = Path(tempfile.mkdtemp(prefix="alarmoment-qa-"))
    try:
        for name in ("scripts", ".github/workflows", "app/src/androidTest", "app/build/outputs/apk"):
            shutil.copytree(ROOT / name, folder / name)
        # The screenshots and logs still go to the usual place.
        reports = ROOT / "app/build/reports"
        reports.mkdir(parents=True, exist_ok=True)
        (folder / "app/build/reports").symlink_to(reports)
        yield folder
    finally:
        shutil.rmtree(folder, ignore_errors=True)


def reserve(port):
    """Keep a phone from being used twice, also by another session. None when it is taken."""
    lock = (Path(tempfile.gettempdir()) / f"alarmoment-lock-{port}").open("w")
    try:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError:
        lock.close()
        return None
    return lock


def in_use(port, reuse):
    """Whether a phone that is not ours to use runs there. The lock only knows about this script."""
    env = environment()
    serial = f"emulator-{port}"
    if serial not in subprocess.run(["adb", "devices"], env=env, capture_output=True, text=True).stdout:
        return False
    return not reuse or not left_on(port, env)


def left_on(port, env):
    """Whether the phone on this port is the one that "test" left on there."""
    answer = subprocess.run(["adb", "-s", f"emulator-{port}", "emu", "avd", "path"], env=env, capture_output=True, text=True).stdout
    path = Path((answer.splitlines() or [""])[0].strip())
    return bool(path.name) and path.exists() and path.parent.resolve() == kept_folder(port).resolve()


def kept_folder(port):
    return Path(os.environ.get("TMPDIR", "/tmp")) / f"alarmoment-phone-{port}"


def wait_to_start():
    """Phones that start together slow each other down, until Android ends its own screen and starts it again."""
    global last_start
    with starting:
        time.sleep(max(0.0, last_start + APART - time.time()))
        last_start = time.time()


@contextmanager
def phone(ports, reuse):
    """The first free phone of these. Waits when all are taken."""
    lock = None
    while not lock:
        for port in ports:
            lock = reserve(port)
            if lock and in_use(port, reuse):
                lock.close()
                lock = None
            if lock:
                break
        else:
            time.sleep(2)
    try:
        if not (reuse and left_on(port, environment())):
            wait_to_start()
        yield port
    finally:
        lock.close()


def working_tree():
    """The hash of everything in the folder now, without touching the index or the stash."""
    with tempfile.TemporaryDirectory() as folder:
        env = {**os.environ, "GIT_INDEX_FILE": f"{folder}/index"}
        git("read-tree", "HEAD", env=env)
        git("add", "-A", env=env)
        return git("write-tree", env=env).strip()


def base():
    """Where this branch left main. None in a copy of the project without main."""
    found = subprocess.run(["git", "merge-base", "origin/main", "HEAD"], cwd=ROOT, capture_output=True, text=True)
    return found.stdout.strip() if found.returncode == 0 else None


def changed_files():
    """What this branch changed. That can be anything when there is no main to compare with."""
    left = base()
    listed = git("diff", "--name-only", left) if left else git("ls-files")
    listed += git("ls-files", "--others", "--exclude-standard")
    return sorted(set(listed.split("\n")) - {""})


def quick():
    tree = working_tree()
    if PASSED.exists() and PASSED.read_text() == tree:
        print("These files already passed the quick checks.")
        return True
    for check in (["check-emulator-shards.py"], ["app-guide.py", "--check"]):
        if subprocess.run([sys.executable, "scripts/" + check[0], *check[1:]], cwd=ROOT).returncode:
            return False
    if shutil.which("shellcheck"):
        scripts = [str(path) for path in sorted((ROOT / "scripts").glob("*.sh"))]
        if subprocess.run(["shellcheck", "-x", *scripts], cwd=ROOT).returncode:
            return False
    # The server's tests need nothing from the app, so they run meanwhile.
    with ThreadPoolExecutor(1) as beside:
        server = beside.submit(server_tests) if any(name.startswith("server/") for name in changed_files()) else None
        app = gradle(":app:testDebugUnitTest", ":app:lintDebug", ":app:compileDebugAndroidTestKotlin")
        if not app or server and not server.result():
            return False
    PASSED.write_text(tree)
    return True


def server_tests():
    began = time.time()
    done = subprocess.run(["./scripts/test-server.sh"], cwd=ROOT, env=environment(), stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    if done.returncode:
        print(done.stdout, flush=True)
    else:
        count = re.search(r"tests (\d+)", done.stdout)
        print(f"Passed {count[1] if count else 'the'} server tests in {time.time() - began:.0f} s", flush=True)
    return done.returncode == 0


def segments_for(name):
    command = [sys.executable, "scripts/check-emulator-shards.py", "--segments-for", name]
    found = subprocess.run(command, cwd=ROOT, capture_output=True, text=True)
    if found.returncode:
        raise SystemExit(found.stderr.strip())
    return found.stdout.split()


def digest(output, passed):
    """What passed, and for each failure its reason and the lines of ours that led there."""
    lines = output.splitlines()
    shown = [line for line in lines if re.match(r"Passed \d+ in |  \d+ s$|Warning:|Failed: ", line)]
    if passed:
        return shown
    report = False
    for line in lines:
        # The runner repeats each failure at the end, after "There was 1 failure:".
        if re.match(r"There (was|were) \d+ failures?:", line):
            report = True
        elif line.startswith(("FAILURES!!!", "OK (")):
            report = False
        elif report and line.strip() and (not line.startswith("\tat ") or "app.bridgealarm" in line):
            shown.append("  " + line.strip()[:400])
    # The phone or the app itself stopped before any test could fail.
    return shown if any(line.startswith("  ") and "at app." in line for line in shown) else shown + lines[-15:]


def test(chosen):
    """No class depends on another one, so the phones share them."""
    groups = {}
    for name in chosen:
        for segment in segments_for(name):
            groups.setdefault((segment, name.split("#")[0]), []).append(name)
    if not build_phone_apps():
        return False

    def run(group):
        segment, suite = group
        # The live challenges read a QR code, so they need a phone with another camera.
        with phone([CAMERA_PORT] if segment in ("qr", "live") else WARM_PORTS, reuse=True) as port:
            env = {**environment(), "ALARMOMENT_KEEP_PHONE": "1", "ALARMOMENT_TEST_PORT_ANDROID": port}
            command = ["scripts/emulator-check.sh", "--in", segment, "--only", " ".join(groups[group])]
            done = subprocess.run(command, cwd=copy, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        LOGS.mkdir(parents=True, exist_ok=True)
        log = LOGS / f"{segment}-{suite}.log"
        log.write_text(done.stdout)
        shown = digest(done.stdout, done.returncode == 0)
        print("\n".join([f"— {segment} on emulator-{port}", *shown]), flush=True)
        # Code 3 is only about a chosen test that this segment did not run.
        passed = done.returncode in (0, 3)
        if not passed:
            print(f"  Everything it said: {log.relative_to(ROOT)}", flush=True)
        skipped = re.findall(r"^Not run here: (\S+)$", done.stdout, re.MULTILINE)
        return passed, set(groups[group]) - set(skipped)

    with snapshot() as copy, ThreadPoolExecutor(len(WARM_PORTS) + 1) as pool:
        results = list(pool.map(run, groups))
    # Another segment may have run it. A test that no segment ran must not look like a success.
    missed = set(chosen).difference(*(ran for _, ran in results))
    for name in sorted(missed):
        print(f"Not run: {name}" + (". It needs the Beta 10 app in ALARMOMENT_BETA10_APK." if name.startswith("BetaUpgradeTest") else ""))
    good = not missed and all(passed for passed, _ in results)
    print("All passed." if good else "FAILED", flush=True)
    return good


def parts_list():
    command = [sys.executable, "scripts/check-emulator-shards.py", "--list"]
    return subprocess.run(command, cwd=ROOT, capture_output=True, text=True, check=True).stdout


def words_in(source):
    """The visible texts and the names that a phone test could mention."""
    texts = re.findall(r'"([^"\\$\n]{4,60})"', source)
    names = re.findall(r"\b(?:fun|class|object) (?:\w+\.)?(\w{5,})", source)
    return {t for t in texts if " " in t or t[0].isupper()} | {n for n in names if n.lower() != n}


def affected():
    """Rank test classes by the words of the change they mention. Rare words count for more."""
    left = base()
    if not left:
        raise SystemExit("This needs main to compare with. Run: git fetch origin main")
    files = changed_files()
    # Some tests need real accounts and never run here.
    listing = parts_list()
    suites, found = {}, Counter()
    for path in TESTS.glob("*.kt"):
        # A file can hold several test classes. Each one gets its own part of the file.
        _, *parts = re.split(r"^(?=class \w)", path.read_text(), flags=re.MULTILINE)
        for part in parts:
            suite = re.match(r"class (\w+)", part)[1]
            if f" {suite} " in listing:
                suites[suite] = part
                if str(path.relative_to(ROOT)) in files:
                    found[suite] = 100
    weight = {}
    for name in files:
        if name.startswith(MAIN) and name.endswith(".kt") and (ROOT / name).exists():
            source = (ROOT / name).read_text()
            diff = git("diff", "-U0", left, "--", name) or source
            changed = "\n".join(line for line in diff.splitlines() if not line.startswith(("+++", "---", "@@")))
            # The rest of a changed file still says which screen it is.
            weight |= {word: 0.2 for word in words_in(source) if word not in weight}
            weight |= {word: 1 for word in words_in(changed)}
    why = {}
    for word, value in weight.items():
        users = [suite for suite, source in suites.items() if word in source]
        for suite in users:
            found[suite] += value / len(users)
            why.setdefault(suite, []).append((value / len(users), word))
    ranked = [suite for suite, score in found.most_common(12) if score >= 0.15]
    for suite in ranked:
        reasons = [word for _, word in sorted(why.get(suite, []), reverse=True)[:4]]
        print(f"{suite:28} {', '.join(reasons) or 'changed itself'}")
    return ranked


def everything(phones):
    if not build_phone_apps():
        return False
    parts = re.findall(r"^Shard (\d+):", parts_list(), re.MULTILINE)
    LOGS.mkdir(parents=True, exist_ok=True)

    def run(part):
        with phone(PORTS, reuse=False) as port, (LOGS / f"part-{part}.log").open("w") as log:
            began = time.time()
            env = {**environment(), "ALARMOMENT_TEST_PORT_ANDROID": port}
            code = subprocess.run(["scripts/emulator-check.sh", "--shard", part], cwd=copy, env=env, stdout=log, stderr=log).returncode
        print(f"Part {part:>2} {'passed' if code == 0 else 'FAILED'} in {(time.time() - began) / 60:.1f} min   {log.name}", flush=True)
        return code == 0

    began = time.time()
    with snapshot() as copy, ThreadPoolExecutor(phones) as pool:
        results = list(pool.map(run, parts))
    print(f"{sum(results)} of {len(results)} parts passed in {(time.time() - began) / 60:.1f} min.")
    return all(results)


def stop():
    env = environment()
    for folder in Path(os.environ.get("TMPDIR", "/tmp")).glob("alarmoment-phone-*"):
        port = folder.name.rsplit("-", 1)[1]
        serial = f"emulator-{port}"
        lock = reserve(port)
        if not lock:
            print(f"Left {serial} on: another session is testing with it.")
            continue
        # Another session can have a phone on this port. Stop only the one from this folder.
        if left_on(port, env):
            subprocess.run(["adb", "-s", serial, "emu", "kill"], env=env, capture_output=True)
            time.sleep(3)
        shutil.rmtree(folder, ignore_errors=True)
        print(f"Stopped {serial}.")
    return True


@contextmanager
def awake():
    """Keep the computer awake. A closed lid still puts it to sleep, and that stops its phones in the middle of a test."""
    clock, running = time.time(), time.monotonic()
    if sys.platform == "darwin":
        subprocess.Popen(["caffeinate", "-i", "-w", str(os.getpid())], stdin=subprocess.DEVNULL, stdout=subprocess.DEVNULL)
    try:
        yield
    finally:
        # Only the first of the two clocks goes on while the computer sleeps.
        slept = (time.time() - clock) - (time.monotonic() - running)
        if slept > 60:
            print(f"The computer slept for {slept / 60:.0f} min meanwhile. Run what failed again before you look for a cause.", flush=True)


def main():
    command, *rest = sys.argv[1:] or ["help"]
    if command == "quick" and not rest:
        return quick()
    if command == "test" and rest:
        return test(rest)
    if command == "affected" and rest in ([], ["--run"]):
        suites = affected()
        return test(suites) if rest and suites else True
    if command == "all" and len(rest) <= 1:
        return everything(int(rest[0]) if rest else 4)
    if command == "stop" and not rest:
        return stop()
    print(__doc__)
    return command == "help"


if __name__ == "__main__":
    with awake():
        passed = main()
    sys.exit(0 if passed else 1)
