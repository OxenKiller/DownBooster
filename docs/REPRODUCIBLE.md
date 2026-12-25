# Check that the app is made from this code

Anybody can build the app from this repository and compare it with the published file. If both are the same, nothing was
added on the way. You don't need the project's signing key for it, and nobody will ever give it to you.

## What was tested

On December 25, 2026, on one Linux computer:

- The unsigned release was built twice, everything from the start, in two different folders. Both files were identical.
- The published **DownBooster 4.6.1** was compared with an unsigned build of the same code. Every byte was the same, except for the
  signature, which only the project can make.

Not tested: another computer, Windows, macOS, another version of Java, or releases before 4.6.1. **If you try it, please
[tell us](https://github.com/OxenKiller/DownBooster/issues) how it went.**

## Do it yourself

You need Git, Python 3, Java 25 and the Android SDK with platform 37 and its build tools. Android Studio brings all but the first two.
`ANDROID_HOME` must be the folder of the SDK. The tested build used Java 25.0.4.1 from Android Studio (JetBrains). Gradle 9.9.4 and the Android
plugin 9.5.3 are set by the project and are downloaded by themselves, checked against fixed checksums.

1. Get the code of the version you want to check, into a new folder:

       git clone --branch v4.6.1 https://github.com/OxenKiller/DownBooster.git downbooster-check
       cd downbooster-check

2. Build it. There must be no `keystore.properties` in the folder; a fresh copy has none:

       ./gradlew --no-build-cache --rerun-tasks :app:assembleRelease

   The result is `app/build/outputs/apk/release/app-release-unsigned.apk`. It can't be installed, only compared.

3. Download the published `.apk` of the same version from the
   [releases](https://github.com/OxenKiller/DownBooster/releases) and compare:

       python3 -I tools/same_app.py DownBooster-4.6.1.apk app/build/outputs/apk/release/app-release-unsigned.apk

   Version 4.6.1 doesn't contain this script yet. For it, take `tools/same_app.py` from the newest code.

4. Check who signed it, because the comparison leaves the signature out:

       apksigner verify --print-certs DownBooster-4.6.1.apk

   The fingerprint must be the one in the [README](../README.md#check-your-download).

**The same app.** means that the published file contains exactly what you built: the code, texts and pictures. For 4.6.1, both lines
start with

    a58a291630ac94fb1081b91943b52ca0f85afab19c7427b49982a0d9236907cb

This proves that the app fits the code. It doesn't prove that the code is good; for that, somebody has to read it. And
you still trust Google's and Gradle's build tools, which both sides used.

## If it isn't the same

Most often it is harmless. Check in this order: is it the same version and an unchanged copy of the code? Is it Java 25? Are the
Android build tools up to date? Then unpack both files with `unzip` into two folders, compare them with `diff -r`, and open an issue
with the names of the files that differ and your versions of Java and the build tools.

## What keeps it this way

In `app/build.gradle.kts`, `vcsInfo.include = false` and `dependenciesInfo` leave out data about the build. The versions of all
tools and libraries are fixed, and `gradle/verification-metadata.xml` has their checksums. Don't add the time, the name of a
computer or a random number to the build. Whoever publishes a release must build it from a clean copy of the commit that gets the tag.
