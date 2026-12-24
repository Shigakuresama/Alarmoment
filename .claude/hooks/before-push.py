#!/usr/bin/env python3
"""Runs the quick checks before a push. GitHub would report the same mistake many minutes later."""

from pathlib import Path
from string import Template
import json
import os
import re
import shlex
import subprocess
import sys

# These change nothing on GitHub that the checks could be about.
HARMLESS = {"--delete", "-d", "--dry-run", "-n"}


def commands(line):
    """The words of each command in a shell line. A quoted text is one word, whatever it says."""
    # The text of a here-document is not a command either.
    line = re.sub(r"<<-?\s*(['\"]?)(\w+)\1([^\n]*)\n(?:.*?\n)??\s*\2(?=\n|$)", r"\3", line, flags=re.DOTALL)
    reader = shlex.shlex(line.replace("\\\n", " "), posix=True, punctuation_chars="();<>|&\n")
    reader.whitespace = " \t\r"
    reader.whitespace_split = True
    reader.commenters = ""
    try:
        words = list(reader)
    except ValueError:
        # A quote without its other half. A check too many is better than one too few.
        words = line.split()
    command = []
    for word in words:
        if word and set(word) <= set("();<>|&\n"):
            yield command
            command = []
        else:
            command.append(word)
    yield command


def pushes(line, folder):
    """The folder of every "git push" in a shell line."""
    names = dict(os.environ)

    def path(word):
        return folder / Path(Template(word).safe_substitute(names)).expanduser()

    for words in commands(line):
        for word in words:
            name, given, value = word.partition("=")
            if not given or not name.isidentifier():
                break
            names[name] = Template(value).safe_substitute(names)
        if len(words) > 1 and words[0] in ("cd", "pushd"):
            folder = path(words[1])
        for place, word in enumerate(words):
            if os.path.basename(word) != "git":
                continue
            rest, where = words[place + 1 :], folder
            while rest and rest[0].startswith("-"):
                if rest[0] == "-C" and len(rest) > 1:
                    where = path(rest[1])
                rest = rest[2 if rest[0] in ("-C", "-c") else 1 :]
            if rest[:1] == ["push"] and not HARMLESS & set(rest):
                yield where


def main():
    call = json.load(sys.stdin)
    line = call.get("tool_input", {}).get("command") or ""
    for folder in pushes(line, Path(call.get("cwd") or ".")):
        found = subprocess.run(["git", "-C", folder, "rev-parse", "--show-toplevel"], capture_output=True, text=True)
        checks = Path(found.stdout.strip()) / "scripts/qa.py"
        if found.returncode or not checks.is_file():
            continue
        done = subprocess.run([checks, "quick"], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        if done.returncode:
            said = "\n".join(done.stdout.splitlines()[-60:])
            print(f"Not pushed: {checks} quick failed. Fix this, then push again.\n{said}", file=sys.stderr)
            # This code stops the push and shows the message to Claude.
            return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
