#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Compares a downloaded app with one you built yourself, byte by byte, apart from the signature.

  same_app.py DownBooster-4.6.1.apk app-release-unsigned.apk

Only the project can sign the app, so a signed and an unsigned file always differ in that one block.
It doesn't check who signed the app: use "apksigner verify --print-certs" for that. Nothing is unpacked or run.
"""
import hashlib
import struct
import sys
from pathlib import Path

END = b"PK\x05\x06"
MAGIC = b"APK Sig Block 42"
MAX_BYTES = 100_000_000


def parts(path):
    """Everything in the file except the signing block, and the size of that block."""
    if Path(path).stat().st_size > MAX_BYTES:
        sys.exit(f"{path}: too large to be this app")
    data = Path(path).read_bytes()
    end = len(data) - 22  # A comment after it would be longer, and the app has none.
    if end < 0 or data[end:end + 4] != END or data[end + 20:] != b"\0\0":
        sys.exit(f"{path}: not an app file, or it has extra data at the end")
    size, directory = struct.unpack_from("<II", data, end + 12)
    if directory + size != end:
        sys.exit(f"{path}: damaged, or it has extra data inside")
    start = directory
    if data[max(0, directory - 16):directory] == MAGIC:
        length = struct.unpack_from("<Q", data, directory - 24)[0]
        start = directory - length - 8
        if length < 24 or start < 0 or struct.unpack_from("<Q", data, start)[0] != length:
            sys.exit(f"{path}: damaged signing block")
    # The end record says where the directory starts, which the signing block moves.
    return data[:start], data[directory:end], data[end:end + 16] + data[end + 20:], directory - start


def main(files):
    sides = [parts(f) for f in files]
    for file, (*rest, block) in zip(files, sides):
        print(f"{hashlib.sha256(b''.join(rest)).hexdigest()}  {file} without its {block} bytes of signature")
    if sides[0][:3] == sides[1][:3]:
        print("The same app.")
        return 0
    print("NOT the same app.")
    return 1


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    sys.exit(main(sys.argv[1:]))
