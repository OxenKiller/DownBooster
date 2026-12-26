#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Helps to translate the app without any online service.

  languages.py list             numbered English texts to translate, one per line
  languages.py add TAG FILE     writes res/values-TAG and res/raw-TAG from lines "number|translation"
  languages.py find TAG WORDS   shows the file and line of a translation, by its words or the English ones
  languages.py ids              writes TextIds.kt, needed after adding, moving or removing an English text
  languages.py check            fails if a language misses a text or breaks a placeholder

Texts that are the same in English and in Spanish share a number. In the lines, \\n is a line break.
"""
import re
import sys
import xml.etree.ElementTree as ET
from functools import cache
from pathlib import Path

RES = Path(__file__).parent.parent / "app/src/main/res"
FOLDERS = {"zh-Hans": "b+zh+Hans", "zh-Hant": "b+zh+Hant", "pt-BR": "pt-rBR", "id": "in", "he": "iw", "sr-Latn": "b+sr+Latn"}
PARTLY = {"values-qaa"}  # Pirate English. The rest is plain English on purpose.
PLACE = re.compile(r"%(?:\d+\$)?[-+0-9.]*[a-zA-Z]|%%")
RIGHT_TO_LEFT = {"ar", "fa", "he", "ur"}
LEVEL = re.compile(r"[-+\u2212]?(?:\d+|%1\$[+]?[.]1f) dB")  # Would be scrambled between their words.
SAME = {"app_name", "github_project"}  # Never translated.


CODE = RES.parent / "kotlin/app/openbooster"


@cache
def long_names():
    """The texts of values/long.xml, whose translations are lines in raw-TAG/long_texts.txt."""
    return list(parse(RES / "values/long.xml")[0])


@cache
def in_layouts():
    """
    The texts that Android reads by itself. Only their translations have to be in its own table. There, each language has
    an index of every text of the same type, so these have a type to themselves: "fraction", as nothing else uses it.
    Among the others, 38 languages times 1500 empty places would take 220 kB.
    """
    files = [RES.parent / "AndroidManifest.xml"] + [f for f in RES.glob("*/*.xml") if not f.parent.name.startswith("values-")]
    return {name for file in files for name in re.findall(r"@(?:string|fraction)/(\w+)", file.read_text())}


@cache
def short_names():
    """All other texts of values/strings.xml, whose translations are lines in raw-TAG/texts.txt. Lists come last."""
    names = [n for n in parse(RES / "values/strings.xml")[0] if n not in in_layouts()]
    return [n for n in names if "#" not in n] + [n for n in names if "#" in n]


FILES = {"texts.txt": short_names, "long_texts.txt": long_names}


def read(folder):
    """Every text by name; items of a list are called name#0, name#1 and so on."""
    texts, plain = parse(RES / folder / "strings.xml")
    if folder == "values":
        more, more_plain = parse(RES / "values/long.xml")
        return texts | more, plain | more_plain
    for file, names in FILES.items():
        file = RES / folder.replace("values", "raw") / file
        if file.exists():
            lines = file.read_text().split("\n")[:-1]
            if len(lines) != len(names()):
                sys.exit(f"{file}: {len(lines)} lines instead of {len(names())}")
            texts |= dict(zip(names(), lines))
    return texts, plain


def parse(file):
    texts, plain = {}, set()
    for node in ET.parse(file).getroot():
        if node.get("translatable") == "false" or node.get("name") in SAME:
            continue
        if node.get("formatted") == "false":
            plain.add(node.get("name"))
        if node.tag in ("string", "item"):
            texts[node.get("name")] = unescape(node.text or "")
        else:
            texts |= {f"{node.get('name')}#{i}": unescape(item.text or "") for i, item in enumerate(node)}
    return texts, plain


def groups():
    english, spanish = read("values")[0], read("values-es")[0]
    found = {}
    for name, text in english.items():
        found.setdefault((text, spanish.get(name, name)), []).append(name)
    return [(text, names) for (text, _), names in found.items()]


def unescape(text):
    return re.sub(r"\\u([0-9a-fA-F]{4})", lambda m: chr(int(m[1], 16)), text).replace("\\'", "'").replace('\\"', '"')


def escape(text):
    text = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    text = text.replace("'", "\\'").replace('"', '\\"')
    return "\\" + text if text[:1] in "@?" else text


def add(tag, file):
    lines = {}
    for line in Path(file).read_text().splitlines():
        if line.strip():
            number, text = line.split("|", 1)
            lines[int(number)] = text.strip()
    everything = groups()
    for number, (text, _) in enumerate(everything, 1):
        if not re.search("[a-zA-Z]", re.sub("dB|RRGGBB", "", PLACE.sub("", text))):
            lines.setdefault(number, text)  # Only symbols and numbers: the same everywhere.
    wrong = sorted(set(range(1, len(everything) + 1)) ^ set(lines))
    if wrong:
        sys.exit(f"{tag}: missing or unknown numbers {wrong}")
    if tag in RIGHT_TO_LEFT:
        lines = {i: LEVEL.sub("\u2066\\g<0>\u2069", text) for i, text in lines.items()}
    texts = {name: lines[i] for i, (_, names) in enumerate(everything, 1) for name in names}
    write(tag, texts)


def rightward(text):
    """Android reads a text in the direction of its first letter, which can be a name in Latin letters."""
    text = text.lstrip("\u200f")
    first = re.search(r"%1\$s|%s|[A-Za-z\u0590-\u08ff]", re.sub(r"%\d\$[^s]*?[df]", "", text))
    mixed = re.search("[\u0590-\u08ff]", text) and first and not re.match("[\u0590-\u08ff]", first[0])
    return "\u200f" + text if mixed else text


def write(tag, texts):
    """Writes every text of a language, given by name and without escapes."""
    if tag in RIGHT_TO_LEFT:
        texts = {name: rightward(text) for name, text in texts.items()}
    body = ""
    for name, text in parse(RES / "values/strings.xml")[0].items():
        if name in in_layouts():
            body += f'    <item type="fraction" format="string" name="{name}">{escape(texts[name])}</item>\n'
    path = RES / f"values-{FOLDERS.get(tag, tag)}" / "strings.xml"
    path.parent.mkdir(exist_ok=True)
    path.write_text(f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{body}</resources>\n')
    for file, names in FILES.items():
        file = RES / f"raw-{FOLDERS.get(tag, tag)}" / file
        file.parent.mkdir(exist_ok=True)
        file.write_text("".join(texts[name] + "\n" for name in names()))


def ids():
    """The code that finds the line of a text. Has to be written again after adding, moving or removing a text."""
    def table(name, about, kind, names):
        lines = "".join(f"    R.{kind}.{n},\n" for n in names)
        return f"\n/** {about} */\ninternal val {name} = intArrayOf(\n{lines})\n"

    short = short_names()
    return (
        "// SPDX-License-Identifier: AGPL-3.0-or-later\n// Written by tools/languages.py ids. Don't change it by hand.\npackage app.openbooster\n"
        + table("SHORT_TEXTS", "The lines of raw/texts.txt. After them come the items of [LISTS].", "string", [n for n in short if "#" not in n])
        + table("LISTS", "The lists in raw/texts.txt.", "array", dict.fromkeys(n.split("#")[0] for n in short if "#" in n))
        + table("LONG_TEXTS", "The lines of raw/long_texts.txt. After them come the questions and answers.", "string", [n for n in long_names() if "#" not in n])
    )


def find(tag, words):
    """Where a translation is, for somebody who wants to correct it."""
    folder = f"values-{FOLDERS.get(tag, tag)}"
    english, texts = read("values")[0], read(folder)[0]
    places = {name: f"{folder.replace('values', 'raw')}/{file}:{i}" for file, names in FILES.items() for i, name in enumerate(names(), 1)}
    for name, text in texts.items():
        if words.lower() in text.lower() or words.lower() in english[name].lower():
            print(f"{places.get(name, folder + '/strings.xml')}\n  {english[name]}\n  {text}")


def check():
    english, plain = read("values")
    bad = 0
    folders = sorted(p.parent.name for p in RES.glob("values-*/strings.xml"))
    for folder in folders:
        texts = read(folder)[0]
        missing = set() if folder in PARTLY else english.keys() - texts.keys()
        problems = [f"missing {n}" for n in missing] + [f"unknown {n}" for n in texts.keys() - english.keys()]
        for name in english.keys() & texts.keys():
            if not texts[name].strip():
                problems.append(f"empty {name}")
            if name not in plain and sorted(PLACE.findall(english[name])) != sorted(PLACE.findall(texts[name])):
                problems.append(f"placeholders in {name}: {texts[name]}")
            if english[name].count("\\n") != texts[name].count("\\n"):
                problems.append(f"line breaks in {name}")
        for problem in problems:
            print(f"{folder}: {problem}")
        bad += len(problems)
    tags = {"en"} | {{v: k for k, v in FOLDERS.items()}.get(f[7:], f[7:]) for f in folders}
    picker = (CODE / "Look.kt").read_text().split("val TAGS")[1].split("\n    )")[0].replace('PIRATE', '"qaa"')
    system = re.findall('locale android:name="(.*?)"', (RES / "xml/locales.xml").read_text())
    for place, listed in (("Look.kt", set(re.findall('"(.*?)"', picker))), ("locales.xml", set(system))):
        for tag in sorted(tags ^ listed):
            print(f"{place}: {tag} is listed or translated, but not both")
            bad += 1
    if (CODE / "TextIds.kt").read_text() != ids():
        print("TextIds.kt is old: run tools/languages.py ids")
        bad += 1
    code = "".join(p.read_text() for p in CODE.glob("*.kt") if p.name != "TextIds.kt")
    for name in sorted({n.split("#")[0] for n in english} - in_layouts() - set(re.findall(r"R\.(?:string|fraction|array)\.(\w+)", code))):
        print(f"{name} is not used")
        bad += 1
    print(f"{len(folders) + 1} languages, {len(english)} texts each, {bad} problems")
    sys.exit(bad > 0)


if __name__ == "__main__":
    match sys.argv[1:]:
        case ["list"]:
            for i, (text, _) in enumerate(groups(), 1):
                print(f"{i}|{text}")
        case ["add", tag, file]:
            add(tag, file)
        case ["ids"]:
            (CODE / "TextIds.kt").write_text(ids())
        case ["find", tag, *words]:
            find(tag, " ".join(words))
        case ["check"]:
            check()
        case _:
            sys.exit(__doc__)
