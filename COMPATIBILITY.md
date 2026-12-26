# Phones

What has really been tested, and nothing else. The details of every test are in [FEATURES.md](FEATURES.md).
A phone that isn't listed may work just as well: nobody has told us yet.

## Real phones

| Phone | Android | Speaker | Wired | Bluetooth | Equalizer | Reported by |
| --- | --- | --- | --- | --- | --- | --- |
| Google Pixel 10a | 17 | **Works.** +9 dB set, +8.6 to +9.0 dB measured by microphone | Not tried | Used, not measured | **Works** | The project |

Also used on this phone: the warning above +12 dB, saving, renaming and deleting presets, every button of the
notification, the floating button, and booster memory. Not yet done there: listening to the virtualizer on headphones,
and TalkBack.

**No phone of any other maker has been tested**, including Samsung, Xiaomi, Huawei, Honor, OPPO, OnePlus, realme, vivo and Motorola.
The app can open the battery pages of several of them, but that too was only tried with a stand-in for the Xiaomi page.

## Emulators

An emulator shows whether the app works with a version of Android. It says nothing about the changes that phone
makers add, or about real speakers.

| Android | What was tested |
| --- | --- |
| 17 | Nearly every feature, most sound effects by measurement |
| 15 | The app was tried, and tells you after the phone closed it |
| 13 | The same, and that Clear voices is accepted and the boost method can be switched |
| 10, 12, 14, 16 | Boost, equalizer, balance and clear sound at a low volume by measurement, and 400 random taps |
| 11 | The app was tried, and tells you after the phone closed it |
| 9 | Many features, including bass and sub-bass by measurement, every language, moving parts of the pages, and the reset |

The app is made for Android 9 and later.
Small screens, foldables and text up to 200% were checked on an emulator.

## Known on some phones

- Some phones accept a sound effect and then ignore it. The sound test in the app shows whether yours does.
- On Android 9, force-closing another equalizer while it runs can block every booster until the phone restarts.
- Many makers close apps to save battery. See **Settings > Help and about > Tips for this phone** in the app.

## Add your phone

Fill in [How it works on my phone](https://github.com/OxenKiller/DownBooster/issues/new?template=phone.yml). It takes
about five minutes, asks for nothing private, and needs a GitHub account. A report that something does **not** work
helps just as much.

For whoever adds the row:

- One row for each phone and Android version, in alphabetical order, with a link to the report under "Reported by".
- **Works** only if the report says so. Everything else is "Not tried", "No difference" or a short description.
- Write a number of dB only if the sound test gave it.
- Keep it when a newer report disagrees, and add the newer one with its app version.
