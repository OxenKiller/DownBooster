#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Checks community presets before they are accepted. Files are only read, never run.

  check_presets.py              every file in presets/
  check_presets.py FILE ...     only these files

The app itself accepts more than this. The rules here are stricter, because these files come from strangers.
"""
import json
import math
import os
import re
import stat
import sys
import unicodedata
from pathlib import Path

FOLDER = Path(__file__).resolve().parent.parent / "presets"
FORMAT = "open-booster-presets"  # The app's first name; older versions read these files too.
FILE_NAME = re.compile(r"[a-z0-9][a-z0-9-]{0,50}\.json")
MAX_BYTES = 64 * 1024
MAX_PRESETS = 30
MAX_NAME = 60  # The app cuts off the rest.
POINTS = range(2, 32)
HZ = (20, 20_000)
DB = (-15, 15)


class Bad(Exception):
    pass


def shown(text):
    """Safe to print: a name could contain codes that change the terminal or reverse the text."""
    return ascii(text if len(text) <= 80 else text[:80] + "...")


def read(path):
    # Not following links and not waiting for a pipe. Not every system has these.
    flags = os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_NONBLOCK", 0) | getattr(os, "O_BINARY", 0)
    if os.path.islink(path):
        raise Bad("is a link, not a file")
    try:
        handle = os.open(path, flags)
    except OSError as e:
        raise Bad(f"can't be opened: {e.strerror}")
    if not stat.S_ISREG(os.fstat(handle).st_mode):
        os.close(handle)
        raise Bad("is not a normal file")
    with os.fdopen(handle, "rb") as file:
        data = file.read(MAX_BYTES + 1)
    if len(data) > MAX_BYTES:
        raise Bad(f"is larger than {MAX_BYTES // 1024} KB")
    try:
        return data.decode("utf-8")
    except UnicodeDecodeError:
        raise Bad("is not UTF-8 text")


def once(pairs):
    """Python and Android keep a different one of two equal keys, so a checked preset might not be the one used."""
    found = {}
    for key, value in pairs:
        if key in found:
            raise Bad(f"has {shown(key)} twice")
        found[key] = value
    return found


def number(text):
    if len(text) > 25:
        raise Bad("has a number that is far too long")
    return float(text)


def refused(text):
    raise Bad(f"has {text}, which is not a number")


def parse(text):
    try:
        return json.loads(text, object_pairs_hook=once, parse_int=number, parse_float=number, parse_constant=refused)
    except RecursionError:
        raise Bad("is nested too deeply")
    except ValueError as e:  # Includes JSON errors, whose text names only the place.
        raise Bad(f"is not valid JSON: {ascii(str(e))}")


def check_name(name):
    if not name.strip() or name != name.strip():
        raise Bad(f"has an empty preset name, or spaces around {shown(name)}")
    if any(unicodedata.category(c)[0] == "C" or unicodedata.category(c) in ("Zl", "Zp") for c in name):
        raise Bad(f"has invisible or control characters in the name {shown(name)}")
    if len(name.encode("utf-16-le")) // 2 > MAX_NAME:  # Counted as the app does.
        raise Bad(f"has a name longer than {MAX_NAME} characters: {shown(name)}")


def check_curve(name, points):
    where = shown(name)
    if not isinstance(points, list) or len(points) not in POINTS:
        raise Bad(f"needs {POINTS[0]} to {POINTS[-1]} points in {where}")
    last = 0
    for point in points:
        if not isinstance(point, list) or len(point) != 2 or not all(type(n) is float and math.isfinite(n) for n in point):
            raise Bad(f"has a point that is not [Hz, dB] in {where}")
        hz, db = point
        if not HZ[0] <= hz <= HZ[1]:
            raise Bad(f"has a frequency outside {HZ[0]} to {HZ[1]} Hz in {where}")
        if hz <= last:
            raise Bad(f"has frequencies that don't rise from low to high in {where}")
        if not DB[0] <= db <= DB[1]:
            raise Bad(f"has a gain outside {DB[0]} to {DB[1]} dB in {where}")
        last = hz


def check(path):
    """The names of the presets in the file."""
    if not FILE_NAME.fullmatch(os.path.basename(path)):
        raise Bad("needs a name of a-z, 0-9 and - that ends in .json")
    content = parse(read(path))
    if not isinstance(content, dict) or set(content) != {"format", "version", "presets"}:
        raise Bad("must have exactly format, version and presets")
    if content["format"] != FORMAT or type(content["version"]) is not float or content["version"] != 1:
        raise Bad(f"must have format {FORMAT} and version 1")
    presets = content["presets"]
    if not isinstance(presets, dict) or not 1 <= len(presets) <= MAX_PRESETS:
        raise Bad(f"must have 1 to {MAX_PRESETS} presets")
    for name, points in presets.items():
        check_name(name)
        check_curve(name, points)
    return list(presets)


def main(files):
    whole = not files
    if whole:
        files = sorted(e.path for e in os.scandir(FOLDER) if e.name != "README.md")
    bad, owner = 0, {}
    for path in files:
        try:
            for name in check(path):
                same = unicodedata.normalize("NFKC", name).casefold()
                if same in owner:
                    raise Bad(f"has the name {shown(name)}, which {shown(os.path.basename(owner[same]))} already uses")
                owner[same] = path
        except Bad as problem:
            print(f"{shown(os.path.basename(path))} {problem}")
            bad += 1
    print(f"{len(files)} files, {len(owner)} presets, {bad} problems")
    return bad > 0


if __name__ == "__main__":
    if any(a.startswith("-") for a in sys.argv[1:]):
        sys.exit(__doc__)
    sys.exit(main(sys.argv[1:]))
