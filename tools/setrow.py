#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Updates one row of FEATURES.md: setrow.py ID STATUS "proof". Development only."""
import sys
from pathlib import Path

path = Path(__file__).resolve().parent.parent / "FEATURES.md"
wanted, status, proof = sys.argv[1:]
lines = path.read_text().splitlines()
hits = [i for i, line in enumerate(lines) if line.startswith(f"| {wanted} |")]
if len(hits) != 1:
    sys.exit(f"{wanted}: found {len(hits)} rows")
feature = lines[hits[0]].split("|")[2].strip()
lines[hits[0]] = f"| {wanted} | {feature} | {status} | {proof} |"
path.write_text("\n".join(lines) + "\n")
