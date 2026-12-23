#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Prints progress bars from FEATURES.md. Development only."""
import sys
from collections import Counter
from pathlib import Path

STATUSES = ("DONE", "PARTLY", "MISSING", "BLOCKED")


def bar(statuses, width=20):
    n = Counter(statuses)
    possible = len(statuses) - n["BLOCKED"]
    percent = 100 * n["DONE"] // possible if possible else 0  # Rounded down, so 100% means all.
    full = width * n["DONE"] // possible if possible else 0
    return (f"[{'#' * full}{'-' * (width - full)}] {percent:3}%  Done {n['DONE']} | Partly {n['PARTLY']}"
            f" | Missing {n['MISSING']} | Blocked {n['BLOCKED']}")


def read(path):
    sections, ids = {}, set()
    for number, line in enumerate(path.read_text().splitlines(), 1):
        if line.startswith("## "):
            section = sections.setdefault(line[3:].strip(), [])
            continue
        if not line.startswith("|") or line.startswith(("| ID ", "|---")):
            continue
        cells = [c.strip() for c in line.strip("|").split("|")]
        problem = (
            "needs 4 columns" if len(cells) != 4
            else f"unknown status {cells[2]!r}" if cells[2] not in STATUSES
            else f"{cells[0]} is used twice" if cells[0] in ids
            else f"{cells[0]} is {cells[2]} without proof or reason" if cells[2] in ("DONE", "BLOCKED") and not cells[3]
            else None)
        if problem:
            sys.exit(f"{path.name}:{number}: {problem}")
        ids.add(cells[0])
        section.append(cells[2])
    return sections


sections = read(Path(__file__).resolve().parent.parent / "FEATURES.md")
print(bar([s for rows in sections.values() for s in rows]), " ALL", "\n")
for name, rows in sections.items():
    print(f"{name:36}", bar(rows, 10))
