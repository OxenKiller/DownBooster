# F-Droid

**Not submitted.** This is what F-Droid would need, and a [draft](app.openbooster.yml) of the file that describes the app to it.
It was written from memory of F-Droid's rules, without looking them up or running its tools, so read
[the current rules](https://f-droid.org/docs/Inclusion_Policy/) first.

## What fits already

| F-Droid wants | Here |
| --- | --- |
| A free license, public code | AGPL-3.0-or-later, on GitHub |
| Only free libraries, from known places | Shizuku API (MIT) and Kotlin (Apache-2.0), from Maven Central; the build plugin is from Google's Maven |
| No trackers, ads, or Google services | None; `tools/privacy.sh` checks the finished app |
| No downloads of code by the app | It has no internet permission |
| No encrypted list of libraries in the app | Switched off in `app/build.gradle.kts` |
| Description, pictures and changes | In `fastlane/metadata/android/en-US`, where F-Droid looks for them |
| A tag for each version | `v4.6.1` and so on |
| The same file from the same code | Yes, on [one computer](../REPRODUCIBLE.md) |

Shizuku isn't needed for any feature, and is free itself, so it shouldn't count as a problem.

## The important choice: who signs

The draft uses `Binaries` and `AllowedAPKSigningKeys`: F-Droid builds the app itself, compares it with the release on GitHub, and then offers
the file signed by the project. Everybody can then switch between GitHub and F-Droid without uninstalling. If the two
ever differ, F-Droid doesn't publish that version.

Without these lines, F-Droid signs with a key of its own. Then nobody can update from one source to the other without
uninstalling first, which deletes all settings. Changing this later is hard, so decide before submitting.

## What is still open

1. **Can F-Droid build it?** The app needs Java 25, Android platform 37 and very new build tools. F-Droid's computers must have them.
   `gradle/gradle-daemon-jvm.properties` asks for Java 25 and may try to download it, which F-Droid might not allow; the draft may need a line that
   installs Java or removes that file.
2. **Is the result the same there?** It was only compared on one computer so far.
3. **Run F-Droid's own checks** on the draft, in a copy of its `fdroiddata` project:

       cp app.openbooster.yml metadata/
       fdroid readmeta
       fdroid lint app.openbooster
       fdroid rewritemeta app.openbooster
       fdroid build -v -l app.openbooster

4. **Update the version** in the draft, with its full commit, to the newest release.
5. **The categories** change from time to time; choose from the current list.
6. **Submitting** is a merge request to `fdroiddata` on GitLab, which needs an account there, and somebody who answers questions. The owner of the project decides
   about that.

Beta versions stay out of F-Droid, because the draft only looks at tags such as `v4.7`. See [beta versions](../BETA.md).
