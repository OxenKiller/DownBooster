#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Helps to translate the app without any online service.

  languages.py list             numbered English texts to translate, one per line
  languages.py add TAG FILE     writes res/values-TAG and res/raw-TAG from lines "number|translation"
  languages.py check            fails if a language misses a text or breaks a placeholder

Texts that are the same in English and in Spanish share a number. In the lines, \\n is a line break.
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

RES = Path(__file__).parent.parent / "app/src/main/res"
FOLDERS = {"zh-Hans": "b+zh+Hans", "zh-Hant": "b+zh+Hant", "pt-BR": "pt-rBR", "id": "in", "he": "iw", "sr-Latn": "b+sr+Latn"}
PARTLY = {"values-qaa"}  # Pirate English. The rest is plain English on purpose.
PLACE = re.compile(r"%(?:\d+\$)?[-+0-9.]*[a-zA-Z]|%%")
RIGHT_TO_LEFT = {"ar", "fa", "he", "ur"}
LEVEL = re.compile(r"[-+\u2212]?(?:\d+|%1\$[+]?[.]1f) dB")  # Would be scrambled between their words.
SAME = {"app_name", "github_project"}  # Never translated.


def long_names():
    """The texts of values/long.xml, whose translations are lines in raw-TAG/long_texts.txt."""
    return list(parse(RES / "values/long.xml")[0]) if (RES / "values/long.xml").exists() else []


def read(folder):
    """Every text by name; items of a list are called name#0, name#1 and so on."""
    texts, plain = parse(RES / folder / "strings.xml")
    if folder == "values":
        more, more_plain = parse(RES / "values/long.xml") if long_names() else ({}, set())
        return texts | more, plain | more_plain
    file = RES / folder.replace("values", "raw") / "long_texts.txt"
    if file.exists():
        lines = file.read_text().split("\n")[:-1]
        if len(lines) != len(long_names()):
            sys.exit(f"{file}: {len(lines)} lines instead of {len(long_names())}")
        texts |= dict(zip(long_names(), lines))
    return texts, plain


def parse(file):
    texts, plain = {}, set()
    for node in ET.parse(file).getroot():
        if node.get("translatable") == "false" or node.get("name") in SAME:
            continue
        if node.get("formatted") == "false":
            plain.add(node.get("name"))
        if node.tag == "string":
            texts[node.get("name")] = node.text or ""
        else:
            texts |= {f"{node.get('name')}#{i}": item.text or "" for i, item in enumerate(node)}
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
    plain = read("values")[1]
    long = long_names()
    out, arrays = [], {}
    for name in parse(RES / "values/strings.xml")[0]:
        base, _, item = name.partition("#")
        if item:
            arrays.setdefault(base, []).append(texts[name])
            if item == "0":
                out.append((base, None))
        else:
            out.append((name, texts[name]))
    body = ""
    for name, text in out:
        if text is None:
            items = "".join(f"        <item>{escape(t)}</item>\n" for t in arrays[name])
            body += f'    <string-array name="{name}">\n{items}    </string-array>\n'
        else:
            extra = ' formatted="false"' if name in plain else ""
            body += f'    <string name="{name}"{extra}>{escape(text)}</string>\n'
    path = RES / f"values-{FOLDERS.get(tag, tag)}" / "strings.xml"
    path.parent.mkdir(exist_ok=True)
    path.write_text(f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{body}</resources>\n')
    file = RES / f"raw-{FOLDERS.get(tag, tag)}" / "long_texts.txt"
    file.parent.mkdir(exist_ok=True)
    file.write_text("".join(texts[name] + "\n" for name in long))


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
    picker = (RES.parent / "kotlin/app/openbooster/Look.kt").read_text().split("val TAGS")[1].split("\n    )")[0].replace('PIRATE', '"qaa"')
    system = re.findall('locale android:name="(.*?)"', (RES / "xml/locales.xml").read_text())
    for place, listed in (("Look.kt", set(re.findall('"(.*?)"', picker))), ("locales.xml", set(system))):
        for tag in sorted(tags ^ listed):
            print(f"{place}: {tag} is listed or translated, but not both")
            bad += 1
    code = {p.name: p.read_text() for p in (RES.parent / "kotlin/app/openbooster").glob("*.kt")}
    listed = re.findall(r"R\.string\.(\w+)", code["LongTexts.kt"].split("intArrayOf(")[1].split("\n    )")[0])
    if listed != [n for n in long_names() if "#" not in n]:
        print("LongTexts.kt: IDS is not in the order of values/long.xml")
        bad += 1
    shows = re.compile(r"(?:getString|getText|setText|setMessage|setTitle)\((?:(?!say\()[^\n])*?R\.string\.(\w+)")
    for file, text in code.items():
        for name in set(shows.findall(text)) & set(long_names()):
            print(f"{file}: {name} is a long text, so show it with say()")
            bad += 1
    print(f"{len(folders) + 1} languages, {len(english)} texts each, {bad} problems")
    sys.exit(bad > 0)


if __name__ == "__main__":
    match sys.argv[1:]:
        case ["list"]:
            for i, (text, _) in enumerate(groups(), 1):
                print(f"{i}|{unescape(text)}")
        case ["add", tag, file]:
            add(tag, file)
        case ["check"]:
            check()
        case _:
            sys.exit(__doc__)
