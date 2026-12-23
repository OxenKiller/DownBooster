# Open Booster

A small, free volume booster for Android. No ads, no tracking, no accounts.

- Boost sound from other apps by up to +30 dB, always starting at 0 dB
- Equalizer with your phone's real bands: draw a curve, use a preset, save your own,
  or paste a GraphicEQ curve such as those from AutoEq
- 24 presets of its own; save, rename, import and export yours
- Bass boost, sub-bass and virtualizer, each explained and switched off with a reason if unsupported
- Separate settings for the speaker, wired headphones and Bluetooth
- Sleep timer, maximum boost, and a button to hear the original sound
- Notification controls, home screen widget and Quick Settings tile
- Loudness check that plays a steady sound and measures the speaker with and without the boost
- Black with red, light, dark and system themes; English and Spanish
- Optional spectrum bars and booster memory, both off by default
- Optional floating button above other apps
- Tells you when an effect fails or another app takes it over

## Privacy

The app has no internet permission, so it cannot send anything anywhere. It uses
only the Android framework, with no third-party SDKs.

| Permission | Why |
| --- | --- |
| `MODIFY_AUDIO_SETTINGS` | Apply the effects and change the volume |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Keep the boost on while you use other apps |
| `POST_NOTIFICATIONS` | Show the boost controls (optional) |
| `SYSTEM_ALERT_WINDOW` | Floating button, off by default (optional) |
| `RECORD_AUDIO` | Loudness check and spectrum bars only, asked for when you use them (optional). Nothing is recorded or saved |

Problem reports are never sent by the app. It shows you the report, then opens GitHub in
your browser, where you decide whether to submit it.

## Good to know

- Effects are attached to audio session 0, the global output mix. The boost uses
  `LoudnessEnhancer`, and falls back to `DynamicsProcessing` with a limiter.
- Android silently suspends most global effects while a music player uses effects of
  its own. `DynamicsProcessing` is exempt, so choosing it in Settings also runs the
  equalizer and bass boost through it. Surround has no such alternative.
- Phones can change the setup they are asked for: a Pixel 10a shortens DynamicsProcessing frames
  from 20 to 10 ms. The app reads back what it got and fits its bands to it.
- The virtualizer often works only with headphones. The app says so when Android isn't using it.
- Some phones accept an effect but ignore it, which no app can detect. Some audio
  paths bypass effects, and phone calls are not boosted.
- Going above +12 dB needs confirmation. Loud settings can distort, and can damage
  hearing and small speakers.
- Don't run two booster or equalizer apps at once: they compete for the same effects.

Needs Android 9 or later.

## Add a language

Translate `res/values/strings.xml` into `res/values-xx/strings.xml`, then add `xx` to `Language.ALL`
in `Look.kt` and to `res/xml/locales.xml`.

## Build

Open the folder in Android Studio, or run:

    ./gradlew assembleDebug

Release builds are signed if a `keystore.properties` file (not committed) defines
`storeFile`, `storePassword`, `keyAlias` and `keyPassword`.

## License

AGPL-3.0-or-later. See [LICENSE](LICENSE). This is an independent project that shares no
code or artwork with any other booster app.
