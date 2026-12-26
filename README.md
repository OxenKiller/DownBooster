<h1 align="center"><img src="docs/images/banner.png" alt="DownBooster. Past 100%, without the ads. Volume booster, equalizer and sound panel for Android."></h1>

<p align="center">
  <b><a href="https://github.com/OxenKiller/DownBooster/releases/latest">Download the latest version</a></b><br>
  Android 9 or later · <a href="#languages">38 languages</a>
</p>

Control the sound of your phone without feeling like someone is listening. No ads, no trackers, no
accounts, no paywalls, and no internet permission.

<p>
  <img src="docs/images/equalizer.png" width="49%" alt="Equalizer page with bass, sub-bass and virtualizer dials and ten bands">
  <img src="docs/images/panel.png" width="49%" alt="Sound panel with boost and media sliders, open above another screen">
</p>
<img src="docs/images/themes.png" alt="The Boost page in seven of the ready-made themes">

<details>
<summary>See it move (9 seconds, no sound)</summary>
<p align="center"><img src="docs/images/demo.gif" width="270" alt="The boost is turned up to +6 dB, three equalizer presets are tried, and the sound panel opens"></p>
</details>

> **Start low.** High boost can damage your hearing and small speakers.

## Contents

[Features](#features) · [Install](#install) · [Check your download](#check-your-download) ·
[First steps](#first-steps) · [Privacy](#privacy) · [Boost every app](#boost-every-app) ·
[Problems and limits](#problems-and-limits) · [Build](#build) · [Contribute](#contribute) · [License](#license)

## Features

**Louder**
- Boost by up to +30 dB. It starts at 0 dB and asks before the first time above +12 dB
- Boost only the apps you choose, and give each app a volume and an equalizer preset of its own
- A test that measures your speaker with and without the boost, so you can see whether it works
- [Measured before and after](docs/MEASUREMENTS.md): +6 dB really is +6 dB, from the lowest note to the highest

**Equalizer**
- 5, 10, 15 or 31 bands, or your phone's own
- 54 presets with search, folders, notes and favorites. Blend two, hear one while you hold it, or share yours as a QR code
- Headphone correction from AutoEq as its own layer, exact points, and separate curves for each ear
- "Too boomy" or "too sharp"? The app fixes it with you step by step
- Fine-tuning: warmer or brighter, less hiss and rumble, softer sharp sounds, even loudness, width
- **Clear voices**: lifts quiet speech and holds back sudden loud sounds, for films, podcasts and late evenings
- **Clearer at low volume**: a boost lifts soft sounds more when the phone is turned down, so that words don't get lost
- **Noisy here?** Listens to the room for 3 seconds and suggests what keeps words clear in that much noise
- Bass boost, sub-bass, and a virtualizer without echo. Strong bass doesn't muffle the voices
- Separate settings for the speaker, wired headphones and each Bluetooth or USB device that gives its name
- Balance between left and right

**Scenes and rules**
- A scene saves boost, equalizer and volumes together, such as Car, Lecture, Party or Whisper
- Rules change the sound by app, device, time of day or kind of sound, and the app tells you which rule did it
- If you allow it, rules also switch the booster on and off again
- Car mode: connect to the car, and the booster starts with larger controls
- Child lock with a PIN, a limit for each device, guest mode, and breaks for your ears
- Commands for Tasker and similar apps, off until you allow them

**Controls above other apps**
- Floating button: tap for the panel, drag to move it, hold and slide to change the boost. Drop it
  on one circle to hide it for now, or on the other to turn it off
- Sound panel with sliders for the boost, volumes and single apps
- Volume keys can open the panel, skip tracks when held, or change only the app you are using
- Notification, home screen widgets, a limiter light and Quick Settings tiles
- Optional gestures: shake to mute, or turn the phone over to pause

**Make it yours**
- 16 ready-made themes, 7 dials, 15 pictures of the music, 5 app icons, and any hex color for every part, the panel and the widget included
- Move, add or remove tabs, parts of the Boost and Equalizer pages, sliders and buttons, with a live preview. Pin the settings you use most to the Boost page
- Simple mode with one dial and one switch, large controls, high contrast and less movement

**Extras**
- "Why is there no sound?" looks for the reason and leads you to the fix
- Sound tools: tone generator, left and right check, Bluetooth delay, rattle finder, speaker tuning, metronome, tuner note, a quiz and more
- Save all settings to a file, with a password if you like, or move them to a new phone by QR code
- Sleep timer that fades the boost out gently and can let the song finish, remembered boost, volume step size, and media that goes quiet with the phone
- Vibration pattern maker, and a voice changer with effects of your own for recordings made in the app
- A lizard. It does very little
- Let chosen apps play at the same time
- Optional bars that follow the music
- Tells you when another equalizer, such as the one Spotify opens, changes the same sound

### Languages

العربية · বাংলা · Български · Čeština · Dansk · Deutsch · Ελληνικά · English · Español · فارسی · Français · עברית ·
हिन्दी · Indonesia · Italiano · 日本語 · 한국어 · Magyar · Melayu · Nederlands · नेपाली ·
Norsk bokmål · Oʻzbek · Polski · Português (Brasil) · Română · Русский · Српски · Srpski (latinica) · Svenska · Kiswahili · ไทย · Türkçe · Українська · اردو ·
Tiếng Việt · 简体中文 · 繁體中文

That covers an official language in 225 of the world's 257 countries and territories (counted with Unicode CLDR data).

The app follows your phone, or choose one in **Settings > Look and feel**. Every language is built in, so
nothing is looked up or sent. There is also Pirate English. The translations were made with AI and native speakers have not checked
them yet: [corrections](#contribute) are very welcome.

[FEATURES.md](FEATURES.md) says how the main features were tested, and [docs/IDEAS.md](docs/IDEAS.md) what became of 325 ideas.

## Install

1. Download the `.apk` file from the [latest release](https://github.com/OxenKiller/DownBooster/releases/latest).
2. Optional but wise: [check your download](#check-your-download).
3. Open it on your phone. Android asks once to allow installing apps from your browser or file manager.

To update, install the newer file over the old one. Your settings are kept.

## Check your download

**1. The file is complete and unchanged.** Every release has a `SHA256SUMS` file. Put it in the same
folder as the app and run:

    sha256sum -c SHA256SUMS                          # Linux
    shasum -a 256 -c SHA256SUMS                      # macOS
    Get-FileHash DownBooster-*.apk -Algorithm SHA256 # Windows PowerShell; compare it yourself

**2. It was signed by this project.** This also catches a changed file with a changed checksum. Use
`apksigner` from the Android SDK build tools:

    apksigner verify --print-certs DownBooster-*.apk

The SHA-256 fingerprint of the certificate must be exactly:

    afcb0ddd2d5cf0d191d74621af8f915ef5473a70b6a4feddc69992ab2c408d96

(The certificate says "Open Booster", the app's first name.) Once the app is installed, Android itself
refuses updates that are signed by anyone else.

**3. It is private.** From a copy of this repository, look for internet access, known trackers and backups:

    tools/privacy.sh DownBooster-*.apk

## First steps

1. Play something, open DownBooster and turn on the switch at the top.
2. Turn the dial slowly. 150% is +6 dB, and +10 dB sounds about twice as loud.
3. No difference? Open **Settings > Boost** and choose another method.
4. For the floating button, open **Settings > Floating controls**.

## Privacy

The app contains no Google library or service. Its notification is made on your phone, so no push service, Google's or
any other, is involved.

Without the internet permission, Android does not let the app send anything anywhere itself. Optional
permissions are asked for only when you turn on the feature that needs them.

### Domains

**The app itself contacts no domain.** These addresses open in your browser, and only when you tap them:

| Domain | When | Why | If you block it |
| --- | --- | --- | --- |
| `github.com` | You tap **Source code**, or **Open GitHub** in a problem report | To read the code or report a problem | Only those two buttons stop working |

> **Warning:** your browser, GitHub and whichever app you download updates with have their own connections and privacy
> rules, and GitHub sees your IP address. If DownBooster ever needs a domain of its own, it will be listed here first
> with the reason.

| Permission | Why |
| --- | --- |
| `MODIFY_AUDIO_SETTINGS` | Apply the effects and change the volume |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Keep the boost on while you use other apps |
| `RECEIVE_BOOT_COMPLETED` | Wait for your rules again after a restart. Only while you let rules switch the booster on (optional) |
| `VIBRATE` | Vibration when you turn controls, and the pattern maker |
| `POST_NOTIFICATIONS` | Show the boost controls (optional) |
| `SYSTEM_ALERT_WINDOW` | Floating button and panel (optional) |
| `RECORD_AUDIO` | Loudness check, noise around you, spectrum bars and voice changer (optional) |
| `ACCESS_NOTIFICATION_POLICY` | Slide the ring or notification volume to silent (optional) |
| `PACKAGE_USAGE_STATS` | See which app is in front, to boost single apps (optional) |
| `DUMP` | Find the sound of every app, to boost single apps (optional, see below) |
| `moe.shizuku.manager.permission.API_V23` | Talk to Shizuku if you use it (optional) |
| Notification access | How long a song still plays, for a sleep timer that lets it finish. Reads no notifications (optional) |
| Accessibility service | Receives the volume keys only. It cannot read the screen (optional) |

- **Recordings** stay in the app until you share or delete them. The microphone is on only while you
  record, run the loudness test or watch the spectrum bars, and stops when you leave the page.
- **Backups:** settings and recordings are left out of cloud backups and of copies to a new phone.
- **Problem reports** are never sent by the app. It shows and copies the report, then opens an empty
  GitHub form in your browser. Nothing is in the link, so you decide whether to paste it.

## Boost every app

Boosting single apps works straight away for music players that announce their sound to Android.
To find the others, allow it once from a computer:

    adb shell pm grant app.openbooster android.permission.DUMP

If you already use [Shizuku](https://shizuku.rikka.app), a button in the app does the same. Neither is
needed for anything else, except that playing apps at the same time needs one of them.

## Problems and limits

- **Something is stuck?** **Settings > Reset the app** makes it like newly installed, so there is no need to delete
  and download it again. It also deletes your presets and recordings.
- **No difference, or odd sound?** Another equalizer may be running on the same sound. Many music
  apps, Spotify for example, open Android's own equalizer from their settings. Turn it off there, and
  don't run two booster apps at once.
- Android can silence the **Standard** boost method while a music app uses effects of its own. The
  **Advanced (DynamicsProcessing)** method, which **Automatic** prefers, avoids that on most phones.
  **Combined** uses both, and leaves it all to Advanced when a music app announces its effects.
- Some phones accept an effect but ignore it. Some sound skips effects, and phone calls are not boosted.
- On older Android versions, force-closing another equalizer while it runs can block every booster until
  the phone restarts. Seen on Android 9.
- The virtualizer is subtle, and meant for headphones.
- If Android stops the app while it boosts single apps, the playing app keeps that boost until you open
  DownBooster again. Older Android versions can also block the normal boost until the phone restarts;
  the app tells you.
- **Stops by itself?** Samsung, Xiaomi, Huawei, Honor, OPPO, realme, vivo and others close apps to save battery.
  DownBooster notices, tells you once, and opens the setting that allows it. Find it later in
  **Settings > Help and about > Tips for this phone**.
- Changing your voice live in calls or other apps is not possible without root.

Tested on a Pixel 10a and on emulators with Android 9, 11, 13, 15 and 17, not yet on real phones of other makers.
[Reports from other phones](https://github.com/OxenKiller/DownBooster/issues) are very welcome.

## Build

You need the Android SDK. Open the folder in Android Studio, or run:

    ./gradlew assembleDebug

Release builds are signed if a `keystore.properties` file defines `storeFile`, `storePassword`,
`keyAlias` and `keyPassword`. Never commit that file or the key.

Gradle checks every library against `gradle/verification-metadata.xml` and stops if one was changed.
After updating a library on purpose, look at what changed and refresh the checksums:

    ./gradlew --write-verification-metadata sha256 assembleRelease lintRelease

## Contribute

- **Report a problem:** in the app, open **Settings > Help and about > Report a problem**, or
  [open an issue](https://github.com/OxenKiller/DownBooster/issues). Issues are public, so leave out anything private.
- **Correct a translation:** `tools/languages.py find xx "words"` shows where it is, or open an issue with the
  wrong words and better ones. See the [translation guide](docs/TRANSLATING.md).
- **Add a language:** the same guide shows how, step by step.
- **Change code:** the rules are no internet permission, no trackers, no ads, and no code or artwork
  taken from other booster apps. Run `tools/privacy.sh` on the finished app.

## License

Copyright (C) 2026 the DownBooster authors. AGPL-3.0-or-later; see [LICENSE](LICENSE). You may use, change and share it, and shared
versions must stay open under the same license. It comes without any warranty.
That also counts for changed versions that people use over a network. This license covers every version of DownBooster.

Outside code in the app: the optional-use Shizuku client (MIT), and the Kotlin and AndroidX annotation
libraries (Apache-2.0); see [THIRD_PARTY.md](THIRD_PARTY.md). This is an independent project, not
affiliated with any other booster app, Spotify or Google.
