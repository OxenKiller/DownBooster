#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Measures boost, equalizer and balance on an emulator.

It plays three quiet notes through Android's own music app and reads what the emulator would have sent to
the loudspeaker, so nothing is heard and no microphone is involved. Each result is compared with the
same notes while the booster is off.

1. Start an AOSP emulator that writes its sound to a file:
     QEMU_AUDIO_DRV=wav QEMU_WAV_PATH=/tmp/sound.wav emulator -avd NAME -no-window
2. Install a debug build: adb install app/build/outputs/apk/debug/app-debug.apk
3. tools/sound_test.py /tmp/sound.wav [emulator-5554]

Only for emulators: it replaces the app's settings while it runs, and puts the old ones back at the end.
Run nothing else that makes sound, and only one test per emulator.
"""
import array
import json
import math
import re
import struct
import subprocess
import sys
import tempfile
import time
import wave
import xml.etree.ElementTree as ET
from pathlib import Path
from xml.sax.saxutils import escape, quoteattr

APP = "app.openbooster"
PLAYER = "com.android.music"
TONES = "/sdcard/Music/downbooster-tones.wav"
RATE = 48_000
NOTES = (125, 1000, 8000)  # Hz. Each lies in the middle of a flat part of CURVE.
LEVEL_DB = -40  # Per note. With +12 dB still too quiet for the limiter, which would change the result.
SECONDS = 8
MEASURE = 3  # Seconds, from the middle of the notes.
CURVE = [6, 6, 6, 6, 0, 0, 0, -6, -6, -6]  # dB for the 10 bands from 31 Hz to 16 kHz.
# At a low media volume: name, settings, least and most change of every note in dB
LOW_VOLUME = 0.45
LOW_CASES = [
    ("Low volume, lift off", {"boost": 6}, False, 5.5, 6.5),
    ("Low volume, soft sounds", {"boost": 6}, True, 8.5, 18),
    ("Low volume, clear voices", {"boost": 6, "voices": True}, True, 10, 32),
]
TRIES = 3
STEADY_DB = 0.3
QUIETEST_DB = -70  # Below this the 16-bit recording is too coarse.

# name, settings, expected change on (left, right) for each note, allowed error in dB
HALF = 20 * math.log10(0.5)
SAME = (0, 0, 0)
CASES = [
    ("Boost 0 dB", {}, (SAME, SAME), 0.5),
    ("Boost 6 dB", {"boost": 6}, ((6,) * 3, (6,) * 3), 0.5),
    ("Boost 12 dB", {"boost": 12}, ((12,) * 3, (12,) * 3), 0.7),
    ("Equalizer", {"eq": CURVE}, ((6, 0, -6), (6, 0, -6)), 1.0),
    ("Equalizer switched off", {"eq": CURVE, "eqOn": False}, (SAME, SAME), 0.5),
    ("Balance 50 to the right", {"balance": 50}, ((HALF,) * 3, SAME), 0.7),
    ("Balance 50 to the left", {"balance": -50}, (SAME, (HALF,) * 3), 0.7),
]


def stop(why):
    sys.exit(f"Stopped: {why}")


class Phone:
    def __init__(self, serial):
        self.serial = serial

    def adb(self, *args, data=None):
        done = subprocess.run(["adb", "-s", self.serial, *args], capture_output=True, text=True, input=data, timeout=60)
        if done.returncode:
            stop(f"adb {' '.join(args)}: {(done.stderr or done.stdout).strip()}")
        return done.stdout

    def shell(self, command, data=None):
        return self.adb("shell", command, data=data)

    def settings(self, name):
        return self.shell(f"run-as {APP} sh -c 'cat shared_prefs/{name}.xml 2>/dev/null || true'")

    def write_settings(self, name, text):
        if text.strip():
            self.shell(f"run-as {APP} sh -c 'mkdir -p shared_prefs && cat > shared_prefs/{name}.xml'", text)
        else:
            self.shell(f"run-as {APP} rm -f shared_prefs/{name}.xml")

    def switch(self):
        """The booster's main switch: whether it is on, and where to tap."""
        for _ in range(10):
            self.shell("rm -f /sdcard/window.xml")  # Or an old screen is read when this fails.
            text = self.shell("uiautomator dump /sdcard/window.xml >/dev/null 2>&1; cat /sdcard/window.xml 2>/dev/null || true")
            if "<?xml" in text:
                for node in ET.fromstring(text[text.index("<?xml"):]).iter("node"):
                    left, top, right, bottom = map(int, re.findall(r"\d+", node.get("bounds")))
                    if node.get("resource-id") == f"{APP}:id/power":
                        return node.get("checked") == "true", (left + right) // 2, (top + bottom) // 2
                    if node.get("resource-id") == "android:id/button1":  # What's new, or a tip.
                        self.shell(f"input tap {(left + right) // 2} {(top + bottom) // 2}")
            time.sleep(1)
        stop("the booster's switch is not on the screen")

    def turn(self, on):
        self.shell(f"am start -W -n {APP}/.MainActivity")
        time.sleep(1.5)
        is_on, x, y = self.switch()
        if is_on != on:
            self.shell(f"input tap {x} {y}")
            time.sleep(1.5)
            if self.switch()[0] != on:
                stop(f"the booster didn't turn {'on' if on else 'off'}")


def preferences(values):
    """An Android settings file."""
    lines = []
    for name, value in values.items():
        key = quoteattr(name)
        if isinstance(value, bool):
            lines.append(f"<boolean name={key} value=\"{str(value).lower()}\" />")
        elif isinstance(value, int):
            lines.append(f"<int name={key} value=\"{value}\" />")
        elif isinstance(value, float):
            lines.append(f"<float name={key} value=\"{value}\" />")
        else:
            lines.append(f"<string name={key}>{escape(value)}</string>")
    return "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n" + "\n".join(lines) + "\n</map>\n"


def make_tones(path):
    """The same notes on both sides, faded in and out so that they don't click."""
    size = 32767 * 10 ** (LEVEL_DB / 20)
    out = array.array("h")
    for i in range(RATE * SECONDS):
        fade = min(1, i / 2400, (RATE * SECONDS - i) / 2400)
        out.extend([round(fade * size * sum(math.sin(2 * math.pi * hz * i / RATE) for hz in NOTES))] * 2)
    if sys.byteorder == "big":
        out.byteswap()
    with wave.open(str(path), "wb") as file:
        file.setnchannels(2)
        file.setsampwidth(2)
        file.setframerate(RATE)
        file.writeframes(out.tobytes())


def recording_format(path):
    """Rate and start of the sound. The sizes in the header are wrong while the emulator still writes."""
    with open(path, "rb") as file:
        head = file.read(4096)
    if head[:4] != b"RIFF" or head[8:12] != b"WAVE":
        stop(f"{path} is not a WAV file")
    at, rate = 12, None
    while at + 8 <= len(head):
        name, size = head[at:at + 4], struct.unpack_from("<I", head, at + 4)[0]
        if name == b"fmt ":
            kind, channels, rate, _, _, bits = struct.unpack_from("<HHIIHH", head, at + 8)
            if (kind, channels, bits) != (1, 2, 16):
                stop(f"needs 16-bit stereo, but the recording has {bits} bits and {channels} channels")
        if name == b"data" and rate:
            return rate, at + 8
        at += 8 + size + size % 2
    stop("the recording has no sound part yet")


def level(samples, rate, hz):
    """How loud one note is in dB, with a window so that the others don't leak in."""
    n = len(samples)
    turn = 2 * math.pi * hz / rate
    re_, im, whole = 0.0, 0.0, 0.0
    for i, s in enumerate(samples):
        w = 0.5 - 0.5 * math.cos(2 * math.pi * i / n)
        re_ += w * s * math.cos(turn * i)
        im += w * s * math.sin(turn * i)
        whole += w
    return 20 * math.log10(max(1e-9, 2 * math.hypot(re_, im) / whole / 32768))


def loudest_part(data, rate):
    """The middle of the notes as (left, right), without the silence around them. None when they were cut short."""
    samples = array.array("h", data[:len(data) // 4 * 4])
    if sys.byteorder == "big":
        samples.byteswap()
    step = rate // 20 * 2  # 50 ms
    peaks = [max(map(abs, samples[i:i + step]), default=0) for i in range(0, len(samples), step)]
    if max(peaks, default=0) < 20:
        stop("the recording is silent. Is the emulator's media volume up, and did the music app open?")
    heard = [i for i, p in enumerate(peaks) if p > max(peaks) / 4]
    middle = (heard[0] + heard[-1]) // 2 * step
    half = rate * MEASURE // 2 * 2
    part = samples[max(0, middle - half):middle + half]
    if heard[-1] - heard[0] < (MEASURE + 1) * 20 or len(part) < 2 * half:
        return None
    return part[0::2], part[1::2]


def measure(phone, recording):
    """The level of each note on the left and on the right. A busy computer can disturb a recording, so it gets more tries."""
    for _ in range(TRIES):
        sides = measure_once(phone, recording)
        if sides:
            return sides
    stop("the sound was not steady, or cut short. The computer may be too busy; run it again")


def measure_once(phone, recording):
    """The same, or None when the sound was not steady or cut short."""
    rate, start = recording_format(recording)
    before = max(start, recording.stat().st_size)
    before += (start - before) % 4  # On a whole sample, or left and right are swapped.
    phone.shell(f"am start -W -n {PLAYER}/.AudioPreview -a android.intent.action.VIEW -d file://{TONES} -t audio/wav")
    time.sleep(SECONDS + 3)
    phone.shell(f"am force-stop {PLAYER}")
    time.sleep(1)
    with open(recording, "rb") as file:
        file.seek(before)
        data = file.read()
    sides = []
    both = loudest_part(data, rate)
    if not both:  # The sound card of an emulator can fail for a moment.
        return None
    for samples in both:
        half = len(samples) // 2
        first, second = ([level(part, rate, hz) for hz in NOTES] for part in (samples[:half], samples[half:]))
        if any(abs(a - b) > STEADY_DB for a, b in zip(first, second)):
            return None
        sides.append([(a + b) / 2 for a, b in zip(first, second)])
    return sides


def set_volume(phone, part):
    """[part] of the full media volume. Android 10 and older have another command, and the one of Android 14 is broken."""
    old = int(phone.shell("getprop ro.build.version.sdk")) < 30
    tool = "media" if old else "cmd media_session"

    def now():
        found = re.search(r"volume is (\d+)", phone.shell(f"{tool} volume --stream 3 --get"))
        return int(found[1]) if found else stop("the media volume can't be read")

    wanted = round(15 * part)
    phone.shell(f"{tool} volume --stream 3 --set {wanted}")
    time.sleep(1)
    for _ in range(20):
        if now() == wanted:
            return
        phone.shell(f"input keyevent {'VOLUME_UP' if now() < wanted else 'VOLUME_DOWN'}")
        time.sleep(0.5)
    stop("the media volume can't be changed")


def set_up(phone, boost=0, eq=(), clearer=True, **more):
    """Stops the app, switched off so that it leaves no effect behind, and starts it with these settings."""
    phone.turn(False)
    phone.shell(f"am force-stop {APP}")
    sound = {"eq": list(eq), "bass": 0, "surround": 0, "subBass": 0, "eqOn": True, "voices": False, "balance": 0} | more
    phone.write_settings("booster", preferences({
        "sound.SPEAKER": json.dumps(sound), "memory": True, "boost.SPEAKER": float(boost), "maxBoost": 12,
        "dynamicsConfirmed": True,  # Or it would ask whether the boost can be heard.
    }))
    phone.write_settings("options", preferences({"bands": len(CURVE)} | ({} if clearer else {"clearer": "off"})))


def main(recording, serial):
    if not re.fullmatch(r"emulator-\d+", serial):
        stop("only for emulators, because it replaces the app's settings")
    phone = Phone(serial)
    if "1" not in phone.shell("getprop ro.kernel.qemu; getprop ro.boot.qemu").split():
        stop(f"{serial} is not an emulator")
    if APP not in phone.shell(f"run-as {APP} pwd"):
        stop("install a debug build of the app first")
    with tempfile.TemporaryDirectory() as folder:
        make_tones(Path(folder) / "tones.wav")
        phone.adb("push", str(Path(folder) / "tones.wav"), TONES)
    if int(phone.shell("getprop ro.build.version.sdk")) >= 30:  # Players may only open what Android has indexed.
        phone.shell("content call --uri content://media --method scan_volume --arg external_primary")
    if int(phone.shell("getprop ro.build.version.sdk")) >= 33:
        phone.shell(f"pm grant {APP} android.permission.POST_NOTIFICATIONS")

    phone.turn(False)
    phone.shell(f"am force-stop {APP}")
    old = {name: phone.settings(name) for name in ("booster", "options")}
    failed = 0
    try:
        set_volume(phone, 1)  # Or loud sound would never reach the limiter.
        set_up(phone)
        off = measure(phone, recording)
        if min(map(min, off)) < QUIETEST_DB:
            stop("the notes are too quiet to measure. Turn the emulator's media volume up")
        for name, settings, expected, allowed in CASES:
            set_up(phone, **settings)
            phone.turn(True)
            now = measure(phone, recording)
            changes = [[a - b for a, b in zip(*pair)] for pair in zip(now, off)]
            wrong = any(abs(c - e) > allowed for pair in zip(changes, expected) for c, e in zip(*pair))
            failed += wrong
            text = "  ".join(f"{side} " + " ".join(f"{c:+5.1f}" for c in its) for side, its in zip(("left", "right"), changes))
            print(f"{'FAIL' if wrong else 'PASS'}  {name:24} {text}  (allowed error {allowed} dB)")
        set_volume(phone, LOW_VOLUME)
        set_up(phone)
        off = measure(phone, recording)
        for name, settings, clearer, least, most in LOW_CASES:
            set_up(phone, clearer=clearer, **settings)
            phone.turn(True)
            changes = [a - b for pair in zip(measure(phone, recording), off) for a, b in zip(*pair)]
            wrong = min(changes) < least or max(changes) > most
            failed += wrong
            print(f"{'FAIL' if wrong else 'PASS'}  {name:24} {' '.join(f'{c:+5.1f}' for c in changes)}  (from {least} to {most} dB)")
    finally:
        set_volume(phone, 1)
        phone.turn(False)
        phone.shell(f"am force-stop {APP}")
        for name, text in old.items():
            phone.write_settings(name, text)
        phone.shell(f"rm -f {TONES} /sdcard/window.xml")
    print(f"Changes in dB at {', '.join(map(str, NOTES))} Hz. {failed} of {len(CASES) + len(LOW_CASES)} failed.")
    return failed > 0


if __name__ == "__main__":
    if len(sys.argv) not in (2, 3) or sys.argv[1].startswith("-"):
        sys.exit(__doc__)
    sys.exit(main(Path(sys.argv[1]), sys.argv[2] if len(sys.argv) == 3 else "emulator-5554"))
