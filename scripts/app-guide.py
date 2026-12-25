#!/usr/bin/env python3
"""Write server/guide.mjs, the text the AI assistant answers questions from.

It comes from the app's own help, tips and tutorials, so the assistant can't say anything the app
doesn't. Run it after changing one of those files. --check only fails when the guide is out of date.
"""
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
APP = ROOT / "app/src/main/java/app/bridgealarm"
GUIDE = ROOT / "server/guide.mjs"
TEXT = r'"((?:[^"\\]|\\.)*)"'
PAIR = rf"(?:BilingualText|tr)\(\s*{TEXT}\s*,\s*{TEXT}\s*,?\s*\)"
# An example or a tip is a title and its text. They read best as one line.
TITLED = re.compile(rf'(?:HelpExample|HelpExtraTip|Tip)\(\s*(?:{TEXT}\s*,\s*)?{PAIR}\s*,\s*{PAIR}')
ONE = re.compile(PAIR)


def kotlin(name):
    return (APP / name).read_text()


def plain(value):
    return json.loads(f'"{value}"'.replace(r"\$", "$").replace(r"\'", "'"))


def lines(code):
    """The English and Spanish lines in [code], in order, with each title beside its text."""
    # The one-word labels above some tips say nothing on their own.
    code = re.sub(rf"\b(?:badge|title) = (?:{PAIR}|\w+)", "", code)
    found = []
    at = 0
    while match := ONE.search(code, at):
        titled = TITLED.search(code, at)
        if titled and titled.start() < match.start():
            _, title, titulo, body, cuerpo = titled.groups()
            found.append((f"{plain(title)}: {plain(body)}", f"{plain(titulo)}: {plain(cuerpo)}"))
            at = titled.end()
        else:
            found.append((plain(match[1]), plain(match[2])))
            at = match.end()
    # A line with a value in it, or one that isn't a sentence, is a label on the screen and not help.
    return [pair for pair in found if "$" not in pair[0] and re.search(r"[.!?…]”?$", pair[0])]


def split(code, mark):
    """[code] cut at every [mark], with the page each piece is about."""
    marks = list(re.finditer(mark, code))
    ends = [it.start() for it in marks[1:]] + [len(code)]
    return [(it[1], code[it.end() : end]) for it, end in zip(marks, ends)]


def body(code, start):
    """The rest of a declaration, up to the next one that starts a line."""
    begin = code.index(start)
    stop = re.compile(r"^(?:internal|private|@|/\*\*|fun |val )", re.M).search(code, begin + len(start))
    return code[begin : stop.start() if stop else len(code)]


def pages():
    navigation = kotlin("Navigation.kt")
    listed = re.search(r"enum class Destination\(.*?\{(.*?);", navigation, re.S)[1]
    names = {it[1]: (it[2], it[3]) for it in re.finditer(rf"([A-Z]+)\({TEXT}, {TEXT}\)", listed)}
    # The tab bar has a shorter name for some, and that is the one to look for.
    names |= {it[1]: (it[2], it[3]) for it in re.finditer(rf"this == ([A-Z]+)\) tr\({TEXT}, {TEXT}\)", navigation)}
    text = {name: [] for name in names}
    for name, code in split(kotlin("PageHelpContent.kt"), r"page = Destination\.(\w+)"):
        text[name] += lines(code)
    steps = body(kotlin("Tutorials.kt"), "private fun Destination.steps()")
    for name, code in split(steps, r"Destination\.(\w+) ->"):
        text[name] += lines(code)
    for name, code in split(kotlin("EditorHelp.kt"), r"page = Destination\.(\w+)"):
        text[name] += lines(code)
    lessons = kotlin("GuideCatalog.kt")
    text["ALARMS"] += lines(body(lessons, "internal fun manualLesson()"))
    text["CALENDARS"] += lines(body(lessons, "internal fun agendaLesson()"))
    text["CALENDARS"] += lines(body(lessons, "internal fun eventsLesson()"))
    text["CHALLENGES"] += lines(body(lessons, "internal fun Task.lesson()"))
    text["TIPS"] += lines(body(kotlin("TipsPage.kt"), "internal fun tipTopics()"))
    return names, text


def write():
    names, text = pages()
    if missing := [name for name, rows in text.items() if not rows]:
        sys.exit(f"No help text found for {', '.join(missing)}. The app's help files changed shape.")
    guides = []
    for language in (0, 1):
        parts = []
        for name, rows in text.items():
            seen = dict.fromkeys(row[language] for row in rows)
            parts.append("\n".join([f"## {names[name][language]}", *(f"- {it}" for it in seen)]))
        guides.append("\n\n".join(parts))

    def titles(language):
        return json.dumps({both[language]: name for name, both in names.items()}, ensure_ascii=False)

    if "`" in "".join(guides) or "${" in "".join(guides):
        sys.exit("The help text holds a character this file can't.")
    return (
        "// Written by scripts/app-guide.py from the app's help, tips and tutorials. Don't edit it here.\n"
        "// The app's pages by the name the person sees.\n"
        f"export const pages = {{\n  en: {titles(0)},\n  es: {titles(1)}\n}}\n\n"
        f"export const guide = {{\n  en: `{guides[0]}`,\n\n  es: `{guides[1]}`\n}}\n"
    ).replace("\\", "\\\\")


if __name__ == "__main__":
    made = write()
    if sys.argv[1:] == ["--check"]:
        if not GUIDE.exists() or GUIDE.read_text() != made:
            sys.exit("server/guide.mjs is out of date. Run python3 scripts/app-guide.py.")
        print("The assistant's guide matches the app's help.")
    else:
        GUIDE.write_text(made)
        print(f"Wrote {GUIDE.relative_to(ROOT)}, {len(made)} characters.")
