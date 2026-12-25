#!/usr/bin/env python3
# SPDX-License-Identifier: AGPL-3.0-or-later
"""Writes res/values/themes.xml: the backgrounds, and the accents to combine with them. Development only."""
import colorsys
import re
from pathlib import Path

RES = Path(__file__).resolve().parent.parent / "app/src/main/res"
HUES, LIGHTNESS = 36, (0.80, 0.70, 0.615, 0.47, 0.36)  # as in Theme.kt
#       background, card, bar and button, outline, text, dim text, dark
BACKGROUNDS = {
    "Black": ("#000000", "#171717", "#272727", "#00000000", "#E2E2E2", "#A0A0A0", True),
    "Amoled": ("#000000", "#000000", "#1A1A1A", "#333333", "#E2E2E2", "#A0A0A0", True),
    "Dark": ("#1C1C1E", "#29292C", "#3A3A3E", "#00000000", "#E8E8E8", "#B4B4B4", True),
    "Midnight": ("#070B18", "#111A30", "#1F2B49", "#00000000", "#DEE6F7", "#9DABC8", True),
    "Forest": ("#06100B", "#10201A", "#1E342A", "#00000000", "#DDEDE4", "#9CB5A8", True),
    "Plum": ("#110816", "#20122A", "#342043", "#00000000", "#EFE2F5", "#B8A3C4", True),
    "Coffee": ("#120C08", "#231A13", "#392B21", "#00000000", "#F1E6DD", "#BDAA9B", True),
    "Light": ("#F6F6F7", "#FFFFFF", "#E2E2E5", "#00000000", "#1A1A1A", "#565656", False),
    "Cream": ("#FBF5E9", "#FFFDF7", "#ECE2CE", "#00000000", "#2A2318", "#655A47", False),
}
PHONE = {  # Android 12 and newer: the colors that the phone took from the wallpaper
    "PhoneDark": ("neutral1_900", "neutral1_800", "neutral2_700", "", "neutral1_100", "neutral2_300", True, "accent1_200", "accent1_900"),
    "PhoneLight": ("neutral1_50", "neutral1_10", "neutral2_200", "", "neutral1_900", "neutral2_700", False, "accent1_600", "accent1_0"),
}


def light(color):
    parts = [int(color[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    r, g, b = (c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4 for c in parts)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def contrast(a, b):
    high, low = sorted((light(a), light(b)), reverse=True)
    return (high + 0.05) / (low + 0.05)


def on(color):
    return max(("#000000", "#FFFFFF"), key=lambda c: contrast(c, color))


def background(name, back, card, track, line, text, dim, dark, accent="", on_accent=""):
    flag = str(not dark).lower()
    items = {
        "obBackground": back, "obSurface": card, "obTrack": track, "obLine": line, "obText": text, "obTextDim": dim,
        "obDark": str(dark).lower(), "android:windowBackground": back, "android:statusBarColor": back,
        "android:navigationBarColor": back, "android:windowLightStatusBar": flag, "android:windowLightNavigationBar": flag,
        "android:textColorPrimary": text, "android:textColorSecondary": dim, "android:switchStyle": "@style/ThickSwitch",
        "android:windowAnimationStyle": "@style/PageMotion",
        "android:colorBackgroundFloating": card if card != "#000000" else "#141414",
    }
    if accent:
        items |= {"obAccent": accent, "obOnAccent": on_accent, "android:colorAccent": accent}
    parent = "android:Theme.Material" + ("" if dark else ".Light") + ".NoActionBar"
    body = "".join(f'\n        <item name="{k}">{v}</item>' for k, v in items.items())
    return f'    <style name="{name}Theme" parent="{parent}">{body}\n    </style>\n'


def file(folder, body):
    path = RES / folder / "themes.xml"
    path.parent.mkdir(exist_ok=True)
    text = '<?xml version="1.0" encoding="utf-8"?>\n<!-- Written by tools/themes.py -->\n<resources>\n' + body + "</resources>\n"
    # Longer comments are written by hand: each stays below the line that it was below.
    for above, comment in re.findall(r"(.*\n)( *<!--\n.*?-->\n)", path.read_text() if path.exists() else "", re.S):
        above = above.splitlines(True)[-1]
        assert text.count(above) == 1, "No place for a comment that was below: " + above
        text = text.replace(above, above + comment)
    path.write_text(text)


for name, (back, card, track, line, text, dim, dark) in BACKGROUNDS.items():
    for under in (back, card, track):
        for front, least in ((text, 7), (dim, 4.5)):
            assert contrast(front, under) >= least, (name, front, under, contrast(front, under))

accents = []
for hue in range(HUES):
    for lightness in LIGHTNESS:
        rgb = colorsys.hls_to_rgb(hue / HUES, lightness, 1 if lightness > 0.6 else 0.9)
        accents.append("#" + "".join(f"{round(c * 255):02X}" for c in rgb))
accents += ["#FFFFFF", "#D0D0D0", "#A8A8A8", "#5C5C5C", "#303030"]

main = "".join(background(n, *b, accents[2], on(accents[2])) for n, b in BACKGROUNDS.items())
main += "".join(background(n, *BACKGROUNDS["Dark" if b[6] else "Light"], accents[2 if b[6] else 3], on(accents[2 if b[6] else 3])) for n, b in PHONE.items())
OWN = ("background", "surface", "track", "line", "text", "text_dim", "accent", "on_accent")  # as in ExactColors.kt
own = dict(zip(OWN, (*BACKGROUNDS["Black"][:6], accents[2], on(accents[2]))))
for n, dark in (("OwnDark", True), ("OwnLight", False)):
    c = ["@color/own_" + name for name in OWN]
    main += background(n, *c[:6], dark, *c[6:])
main += "    <!-- ExactColors.kt changes these. -->\n" + "".join(f'    <color name="own_{name}">{c}</color>\n' for name, c in own.items())
for i, c in enumerate(accents):
    main += f'    <style name="Accent{i}">\n        <item name="obAccent">{c}</item>\n        <item name="obOnAccent">{on(c)}</item>\n        <item name="android:colorAccent">{c}</item>\n    </style>\n'
main += '    <array name="accents">\n' + "".join(f"        <item>@style/Accent{i}</item>\n" for i in range(len(accents))) + "    </array>\n"
main += '    <integer-array name="accent_colors">\n' + "".join(f"        <item>0xFF{c[1:]}</item>\n" for c in accents) + "    </integer-array>\n"
file("values", main)


def phone(name):
    return "@android:color/system_" + name


file("values-v31", "".join(
    background(n, *(phone(c) for c in b[:3]), "#00000000", phone(b[4]), phone(b[5]), b[6], phone(b[7]), phone(b[8])).replace('floating">@android:color/system_', 'floating">@android:color/system_')
    for n, b in PHONE.items()))
print(len(accents), "accents,", len(BACKGROUNDS), "backgrounds")
