# Contributing

Thank you for helping. You don't have to write code: a report from your phone or one better word in a translation
helps a lot. GitHub is public and needs an account, so leave out anything private.

| I want to | Go to |
| --- | --- |
| Report a problem | [Something doesn't work](https://github.com/OxenKiller/DownBooster/issues/new?template=bug.yml) |
| Tell how it works on my phone | [How it works on my phone](https://github.com/OxenKiller/DownBooster/issues/new?template=phone.yml) |
| Correct or add a language | [Translation guide](docs/TRANSLATING.md) |
| Share an equalizer preset | [Community presets](presets/README.md) |
| Suggest something | Look at the [roadmap](ROADMAP.md), then [open an issue](https://github.com/OxenKiller/DownBooster/issues) |
| Change code | Read on |

**A security problem** that others could misuse: don't describe it in a public issue. Open one that says only that
you found one, without details, so that a private way can be arranged.

## Rules that never change

- No internet permission, no ads, no trackers, no accounts, no paid parts.
- No Google libraries, and no new library without a very good reason.
- No code, pictures or texts from other booster apps. Everything must be your own, or free to use under a license
  that fits the AGPL, and then listed in [THIRD_PARTY.md](THIRD_PARTY.md).
- The boost starts at 0 dB, nothing gets louder suddenly, and the warning above +12 dB can't be skipped.
- Anything that changes the sound or acts by itself is off until the user turns it on.
- A new permission needs a feature that can't work without it. It is asked for when that feature is turned on.
- What fails is shown to the user. Nothing pretends to work.
- Nothing may need root, and nothing may work only with Shizuku.

## Change code

1. For anything bigger than a small fix, open an issue first, so that no work is wasted.
2. Build it: see [Build](README.md#build). The app is Kotlin with Android's own parts only, for Android 9 and later.
3. Keep it small and plain, like the code around it. Comments say why, not what. New files start with
   `// SPDX-License-Identifier: AGPL-3.0-or-later`.
4. Texts that users see go into the resource files, in short and simple sentences. Read them with `say()`.
   After you add, move or remove one, run `tools/languages.py ids`.
5. Check it:

       ./gradlew assembleDebug lintDebug
       tools/languages.py check
       ./gradlew assembleRelease
       tools/privacy.sh app/build/outputs/apk/release/app-release-unsigned.apk

6. Say in the pull request what you tested, and on which phone or emulator. "It compiles, I haven't tried it" is a fine
   answer, as long as it is true. Add a row to [FEATURES.md](FEATURES.md) only with real proof.

If you change a library, look at what changed and refresh the checksums as described in [Build](README.md#build).

Your work is published under [AGPL-3.0-or-later](LICENSE), like the rest. Git writes your name and e-mail address into every
commit, for everybody to see and for good. If you don't want that, use GitHub's noreply address.
