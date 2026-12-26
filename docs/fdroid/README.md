# F-Droid

**Not submitted.** This is what F-Droid would need, and a [draft](app.openbooster.yml) of the file that describes the app to it.
F-Droid's own tools (fdroidserver 2.4.6) accept the draft, and find nothing forbidden in the code of 4.8. Read
[the current rules](https://f-droid.org/docs/Inclusion_Policy/) before submitting.

## What fits already

| F-Droid wants | Here |
| --- | --- |
| A free license, public code | AGPL-3.0-or-later, on GitHub |
| Only free libraries, from known places | Shizuku API (MIT) and Kotlin (Apache-2.0), from Maven Central; the build plugin is from Google's Maven |
| No trackers, ads, or Google services | None; `tools/privacy.sh` checks the finished app |
| No downloads of code by the app | It has no internet permission |
| No encrypted list of libraries in the app | Switched off in `app/build.gradle.kts` |
| Description, pictures and changes | In `fastlane/metadata/android/en-US`, where F-Droid looks for them |
| A tag for each version | `v4.8` and so on |
| The same file from the same code | Yes, on [one computer](../REPRODUCIBLE.md) |

Shizuku isn't needed for any feature, and is free itself, so it shouldn't count as a problem.

## The important choice: who signs

The draft uses `Binaries` and `AllowedAPKSigningKeys`: F-Droid builds the app itself, compares it with the release on GitHub, and then offers
the file signed by the project. Everybody can then switch between GitHub and F-Droid without uninstalling. If the two
ever differ, F-Droid doesn't publish that version.

Without these lines, F-Droid signs with a key of its own. Then nobody can update from one source to the other without
uninstalling first, which deletes all settings. Changing this later is hard, so decide before submitting.

## What was tried

On December 26, 2026, on the project's computer, with fdroidserver 2.4.6:

- `fdroid lint` and `fdroid rewritemeta` have nothing to say about the draft.
- `fdroid scanner` finds nothing forbidden in the code of 4.8.
- `fdroid build` builds 4.8 from GitHub. The result matches the published file, and the signature is the allowed one.
- F-Droid's list of trusted Gradle versions has 9.9.4, and Debian 13, which its computers use, offers Java 25. The draft installs it.

## What is still open

1. **F-Droid's own computers.** The trial ran on a computer that already had Java 25, Gradle 9.9.4 and Android platform 37. Theirs must be able to get all three,
   and use the Java from Debian instead of the one from Android Studio. If the result differs there, F-Droid doesn't publish the version.
2. **Update the version** in the draft, with its full commit, to the newest release.
3. **Repeat the checks** with that version, in a copy of the `fdroiddata` project:

       cp app.openbooster.yml metadata/
       fdroid lint app.openbooster
       fdroid scanner app.openbooster
       fdroid build -v -l app.openbooster

4. **Submitting** is a merge request to `fdroiddata` on GitLab, which needs an account there, and somebody who answers questions. The owner of the project decides
   about that.

Beta versions stay out of F-Droid, because the draft only looks at tags such as `v4.8`. See [beta versions](../BETA.md).
