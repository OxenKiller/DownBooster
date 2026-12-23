# DownBooster

Make your phone louder without being spied on. A free, open-source volume booster, equalizer and
sound panel for Android. No ads, trackers, accounts or internet permission.

**Start low:** high boost can damage speakers or hearing.

## Features

**Louder**
- Boost other apps by up to +30 dB. It starts at 0 dB and warns before the first time above +12 dB
- Boost only the apps you choose, and give each app a volume of its own
- Loudness check that measures the speaker with and without the boost

**Equalizer**
- 5, 10, 15 or 31 bands, or your phone's own
- 24 presets; save, rename, import and export yours, or paste a GraphicEQ curve such as those from AutoEq
- Bass boost, sub-bass and virtualizer
- Separate settings for the speaker, wired headphones and Bluetooth

**Controls**
- Floating button: tap for the panel, drag to move it, or hold and slide to change the boost
- Panel with sliders for boost, volumes and single apps. Move, add or remove its sliders and buttons
- Volume keys can open the panel; hold them to skip tracks (both off by default)
- Notification, home screen widget and Quick Settings tile
- Volume keys can change just the app you are using
- Tabs and Boost page sections that you can move, add or remove

**Extras**
- Sleep timer, volume step size, and media that goes quiet with the phone
- Vibration pattern maker
- Voice changer for recordings made in the app
- Let chosen apps play at the same time
- Black with red, light, dark and system themes; English and Spanish
- Optional spectrum bars and booster memory

[FEATURES.md](FEATURES.md) lists every feature with its status and how it was tested.

## Install

Needs Android 9 or later. There is no download yet, so [build it](#build) yourself.

## Privacy

Without the internet permission, the app cannot send anything anywhere itself. Voice recordings
stay in the app until you share or delete them. Optional permissions are asked for only when you
turn on the feature that needs them.

| Permission | Why |
| --- | --- |
| `MODIFY_AUDIO_SETTINGS` | Apply the effects and change the volume |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Keep the boost on while you use other apps |
| `VIBRATE` | Vibration when you turn controls, and the pattern maker |
| `POST_NOTIFICATIONS` | Show the boost controls (optional) |
| `SYSTEM_ALERT_WINDOW` | Floating button and panel (optional) |
| `RECORD_AUDIO` | Loudness check, spectrum bars and voice changer (optional) |
| `ACCESS_NOTIFICATION_POLICY` | Slide the ring or notification volume to silent (optional) |
| `PACKAGE_USAGE_STATS` | See which app is in front, to boost single apps (optional) |
| `DUMP` | Find the sound of every app, to boost single apps (optional, see below) |
| `moe.shizuku.manager.permission.API_V23` | Talk to Shizuku if you use it (optional) |
| Accessibility service | Receives the volume keys only. It cannot read the screen (optional) |

Problem reports are never sent by the app. It shows you the report and copies it, then opens an
empty GitHub form in your browser. Nothing is in the link, so you decide whether to paste it.

Settings and recordings are left out of cloud backups and of copies to a new phone. To check a
finished app file for internet access, known trackers and backups, run `tools/privacy.sh app-release.apk`.

## Reaching every app

Boosting single apps works straight away for music players that announce their sound to Android.
To find the others, allow it once from a computer:

    adb shell pm grant app.openbooster android.permission.DUMP

If you already use [Shizuku](https://shizuku.rikka.app), a button in the app does the same.
Neither is needed for anything else, except that playing apps at the same time needs one
of them. The app shows the exact command.

## Good to know

- Android silently suspends most global effects while a music player uses effects of its own.
  If the boost or equalizer makes no difference, choose `DynamicsProcessing` in Settings.
- Some phones accept an effect but ignore it, which no app can detect. Some audio paths bypass
  effects, and phone calls are not boosted.
- The virtualizer often works only with headphones. The app says so when Android isn't using it.
- Changing your voice live in calls or other apps is not possible without root.
- Loud settings can distort, and can damage hearing and small speakers.
- If the app is force-stopped while boosting single apps, the app that was playing keeps that boost until its
  sound restarts. DownBooster repairs what it can and tells you if the phone needs a restart.
- Don't run two booster or equalizer apps at once: they compete for the same effects.

So far it has been tested on a Pixel 10a and on emulators with Android 9, 13 and 17.
Reports from other phones are welcome: [open an issue](https://github.com/OxenKiller/DownBooster/issues).

## Build

Open the folder in Android Studio, or run:

    ./gradlew assembleDebug

Release builds are signed if a `keystore.properties` file (not committed) defines
`storeFile`, `storePassword`, `keyAlias` and `keyPassword`.

## Add a language

Translate `res/values/strings.xml` into `res/values-xx/strings.xml`, then add `xx` to `Language.ALL`
in `Look.kt` and to `res/xml/locales.xml`.

## License

AGPL-3.0-or-later. See [LICENSE](LICENSE).

The only outside library is the [Shizuku API](https://github.com/RikkaApps/Shizuku-API) client (MIT).
This is an independent project that shares no code or artwork with any other booster app.
