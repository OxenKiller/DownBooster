# Features

Development tracking only; not part of the app. Run `python3 tools/progress.py` for the progress bars.

Status: **DONE** works, with a test or real-phone check as proof. **PARTLY** some code exists, or not (fully) tested.
**MISSING** not started. **BLOCKED** impossible without root or Samsung access.
"Phone" is a Pixel 10a with Android 17. "Emulator" is Android 17 unless another version is named.

## 1. Volume

| ID | Feature | Status | Proof |
|---|---|---|---|
| V1 | Large boost knob | DONE | Phone: +9 dB set, +9.0 dB measured in Android's own signal log |
| V2 | System media volume slider | DONE | Emulator |
| V3 | Quick buttons: Mute, 30, 60, 100, 125, 150, 175%, Max | DONE | Emulator |
| V4 | 100% = 0 dB, Max = chosen limit | DONE | Emulator |
| V5 | Maximum boost 5 to 30 dB, default 12 | DONE | Emulator, measured: 5, 10, 12, 15, 20, 25 and 30 dB each give exactly that |
| V6 | Warning above 12 dB | DONE | Phone; emulator: asked once, remembered after off/on and restart, can be switched back on |
| V7 | Loudness check, before and after | DONE | Phone: +9 dB set, +8.6 to +9.0 dB by microphone |
| V8 | Boost on wired headphones and Bluetooth | PARTLY | Phone: used with Bluetooth headphones; not measured, and wired headphones not tried |
| V9 | Hold and slide on the floating button | DONE | Emulator: half-dB steps both ways, stops at +12 dB |
| V10 | Move, remove and add sections on the Boost page | DONE | Emulator, Android 9 and 17: moved, removed and added parts, shown live in the preview; kept after restart |
| V11 | Move and hide the tabs | DONE | Emulator, Android 9: moved, hidden, kept after restart; Boost and Settings cannot be hidden |

## 2. Equalizer

| ID | Feature | Status | Proof |
|---|---|---|---|
| E1 | On/off switch | DONE | Phone |
| E2 | Uses the phone's real bands and range | DONE | Phone; per-note measurement on emulator |
| E3 | Bass boost knob | DONE | Emulator 9 and 17: dial or bar on the Equalizer page; steady to about 0.1 dB |
| E4 | Virtualizer knob | PARTLY | Own widening without echo; measured on emulator 17: wider, with voices as loud and nearly as clean as before. Android's own virtualizer is only for phones that refuse it. Not yet heard on headphones |
| E5 | Sub-bass control | DONE | Emulator 9 and 17, measured: about +13 dB at 31 Hz, also with the Automatic method |
| E6 | Adjustable bass intensity | DONE | Emulator, measured at 31 Hz: 6, 12, 18 and 24 dB give +5.9, +11.8, +17.7 and +23.6 |
| E7 | Short help notes | DONE | Emulator |
| E8 | Unsupported effects disabled, with the reason | PARTLY | Idle virtualizer message seen on phone; no phone that lacks an effect was tested |
| E9 | More control: 10-band equalizer and other band counts | DONE | Emulator, measured: 5, 10, 15, 31 and the phone's own bands; the curve is kept when switching to finer bands |
| E10 | Clear voices | DONE | Emulator 17, measured: loud speech +8.5 dB, and soft sounds follow the media volume; accepted on 9 and 13; kept after restart. Not yet heard on a phone |
| E11 | Clearer at low volume, on by default | DONE | Emulator 9 and 17, measured: with +6 dB at 45% volume, soft sounds get +11 to +12 dB (+9 to +10 on Android 9), or the plain +6 with the switch off. On Bluetooth only calculated |

## 3. Presets

| ID | Feature | Status | Proof |
|---|---|---|---|
| P1 | 43 built-in presets with original curves | DONE | Emulator, measured at ten frequencies: the first 24 within 0.5 dB of their curves; Deep, Treble and Vocals also on the phone. The 18 left of those added in 4.7 are starting points that nobody has judged by ear |
| P2 | Save, rename, edit, delete | DONE | Phone: save, rename, delete; emulator: Replace |
| P3 | Import and export as a local file | DONE | Emulator |

## 4. Controls

| ID | Feature | Status | Proof |
|---|---|---|---|
| C1 | Notification with level, on/off and stop | DONE | Phone: every button; Stop removes the effect and the service |
| C2 | Quick Settings tile | DONE | Emulator |
| C3 | Home screen widget | DONE | Emulator |
| C4 | Floating button, off by default, asks when turned on | DONE | Phone: asks, shows over other apps, hides in the app; dragging on emulator |
| C5 | Previous, play/pause, next through media keys | DONE | Emulator: a player received all three keys |
| C6 | Floating panel with sliders, like a sound assistant | DONE | Emulator: opens from the button with boost, media and app sliders |
| C7 | Choose which apps are boosted | DONE | Emulator, measured: one app +6.0 dB while another stays at 0.0; also without computer access, by announced session and by app in front |
| C8 | Drag sliders and buttons to another place in the panel | DONE | Emulator |

## 5. Settings

| ID | Feature | Status | Proof |
|---|---|---|---|
| S1 | Vibration strength, off to strong | PARTLY | Emulator: off sends nothing; light, medium and strong send three different vibrations. How they feel was not compared on phone |
| S2 | Booster memory, off by default | DONE | Phone: off starts at 0 dB, on starts at the last boost |
| S3 | Themes: light, dark, system, black with red | DONE | Emulator 9 and 17: 16 ready-made themes in a drop-down, and any hex color for each part; colors that would hide something are refused |
| S4 | 38 languages, and a button back to the phone's language | DONE | Emulator, Android 9 and 17: main pages opened in every language, right to left included; button tested both ways. Wording not checked by native speakers |
| S4b | Warning when another equalizer changes the same sound | DONE | Emulator, Android 9 and 17: shown for Android's own equalizer, can be kept, gone when it is switched off |
| S5 | Spectrum bars, off by default, explained first | DONE | Emulator 9 and 17: switched on, removed and moved in Customize this page; smooth at the full frame rate |
| S6 | FAQ, license, permission list, phone tips | DONE | Phone |
| S7 | Source code link and issue reports on GitHub | DONE | Emulator: Source code and Report issue open GitHub; address is OxenKiller/DownBooster |
| S8 | Sleep timer | DONE | Emulator 9 and 17: set from its card, whose heading shows the time left |
| S9 | Asks whether the boost is audible, switches method | DONE | Emulator, Android 9 and 13 |
| S10 | Reset the app: delete everything saved and start again | DONE | Emulator, Android 9 and 17: booster on, settings, recording and language gone, new process, Cancel keeps all; 6 more resets with rapid taps |

## 6. Rules

| ID | Feature | Status | Proof |
|---|---|---|---|
| R1 | AGPL-3.0-or-later, original code and art | DONE | LICENSE and file headers; outside code is listed in THIRD_PARTY.md |
| R2 | No INTERNET permission | DONE | Checked in the final APK |
| R3 | No ads, trackers, accounts or paywalls | DONE | `tools/privacy.sh` finds none in the finished app; libraries are checked by checksum |
| R4 | Stays on in the background, releases effects on stop | DONE | Phone. Emulator 9 and 17, measured: a boost left by a killed app is removed when the app opens |
| R5 | Failures are always shown | DONE | Emulator, provoked: effects missing, effect taken by another app, blocked after being killed, no overlay permission; each is shown |
| R6 | TalkBack | PARTLY | No unlabelled controls found; not used with TalkBack itself |
| R7 | Large text | DONE | Emulator at 200% |
| R8 | Works on other makers' phones | PARTLY | Pixel, and emulators with Android 9, 11, 13, 15 and 17 only. Small screens, foldables and text up to 200% checked on an emulator |
| R9 | Notices when the phone closed it | PARTLY | Emulators 9 to 17: told once after being killed while on, not after switching off or updating; opened a stand-in for the Xiaomi page. Pages of real makers not tried |

## 7. New A: normal permissions

| ID | Feature | Status | Proof |
|---|---|---|---|
| N1 | Volume step size | DONE | Emulator: 3-step volume by button and volume key; boost step setting saved and used |
| N2 | Media manner mode | DONE | Emulator: mutes on silent and vibrate, comes back, respects a manual change |
| N3 | Vibration pattern maker | DONE | Emulator: Android's vibration log shows the drawn times and all three strengths |

## 8. New B: overlay and accessibility

| ID | Feature | Status | Proof |
|---|---|---|---|
| N4 | Custom volume panel on the volume keys | DONE | Emulator, real key events: opens, steps, holding repeats, closes itself; camera and a stopped service fall back to Android's panel |
| N5 | Choose and reorder sliders | DONE | Emulator, Android 9 and 17: sliders and buttons added, removed and reordered, shown live in the preview |
| N6 | Panel looks | DONE | Emulator: color, light, texture, size and side |
| N7 | Volume key shortcuts for media | DONE | Emulator: next, previous and play/pause received by a player; volume untouched |
| N13 | Volume keys change the volume of the open app | DONE | Emulator, Android 9 and 17, measured: 85% gives -2.8 dB with the media volume unchanged; the home screen changes media as usual |

## 9. New C: advanced, Shizuku optional

No feature may depend on Shizuku alone: each needs another way to work, and the app must run fully without it.

| ID | Feature | Status | Proof |
|---|---|---|---|
| N8 | Separate volume for each app, add and delete | DONE | Emulator, measured: 50% lowers only that app by 12 dB; add and remove work |
| N9 | Dual slider for the app's own volume | DONE | Emulator 17: appears below 100%, follows the app volume, left out when the app already has a slider |
| N10 | Chosen apps play at the same time, originals restored | DONE | Emulator, measured: second app normally silences the first; with the setting both play; undo restores it. By computer command and by Shizuku |

## 10. New D: limited

| ID | Feature | Status | Proof |
|---|---|---|---|
| N11 | Voice changer for recordings made in the app | DONE | Every effect measured; recording, play, save, share and delete on emulator |
| N12 | Live voice change in other apps | BLOCKED | Android gives a normal app no way to replace another app's microphone sound; needs root or system access |

## 11. New in 4.7

All of these are new. "Emulator" is Android 17 and 9 where both are named; nothing here was tried on a real phone yet.
[docs/IDEAS.md](docs/IDEAS.md) has the full list of ideas and what became of them.

| ID | Feature | Status | Proof |
|---|---|---|---|
| X1 | Scenes, by button, tile, command or rule | DONE | Emulator 17 and 9: boost and curve arrive, the tile shows the name and updates while visible |
| X2 | Rules by app, device, time and kind of sound | DONE | Emulator 17: time over midnight, app in front, and music, film and speech told apart. Rules by Bluetooth device were not tried with a real one |
| X3 | Child lock with a PIN, limits for devices, guest mode | DONE | Emulator 17: nine ways to get louder tried, none got past |
| X4 | Commands for other apps, off by default | DONE | Emulator 17: wrong key refused, never above +12 dB |
| X5 | Sleep timer lets the song finish | DONE | Emulator 17: off 0.2 s after the end of the song |
| X6 | Boost fades in when music resumes | DONE | Emulator 17, measured: 2 dB per second up to the chosen boost |
| X7 | Backup with a password, or as a QR code | DONE | Emulator 17 and 9: wrong password refused, file unreadable without it, code read by a scanner and pasted on the other phone |
| X8 | Dial and vibration follow the beat | DONE | Emulator 17: filmed with two beats a second. How the vibration feels was not tried |
| X9 | Offer to save a curve made three times | DONE | Emulator 9 |
| X10 | Widgets with buttons and presets | DONE | Emulator 17 |
| X11 | Speaker tuning, rattle finder, Bluetooth delay, before and after | PARTLY | Open and run on an emulator, which has no real speaker or microphone. The results were not checked on a phone |
| X12 | Hearing comparison and hearing aid scene | PARTLY | Work on an emulator; not tried by people with hearing loss. Not medical |
| X13 | Update from 4.6.1 keeps the settings | DONE | Emulator 9, with the release build |
| X14 | Rules that switch the booster on and off | DONE | Emulator 17 and 9: by device, time and music, after being closed, and after a real restart of 17 |
| X15 | Car mode | DONE | Emulator 9 with a made-up wired device, 17 with the speaker: starts, larger controls, ends. Not tried in a real car |
| X16 | Question about a new device | DONE | Emulator 9 with made-up wired devices: asks once for each. Emulator 17 accepts no made-up device, so not tried there |
| X17 | Party mute button, audiobook sleep timer | DONE | Emulator 17 and 9 |
| X18 | Pinned settings | DONE | Emulator 17 and 9: by touch, on and off again |
| X19 | Limiter light widget | DONE | Emulator 17 and 9: grey, green, yellow, red. An estimate from the settings, not a measurement |
| X20 | Equalizer preset for one app | DONE | Emulator 17 and 9: chosen, saved, removed. Its sound was not measured |