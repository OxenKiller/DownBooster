// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.IOException
import java.util.Date

/** Remembers the last crash on this phone, so the user can choose to report it. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        val system = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                Report.crashFile(this).writeText("${Date()}\n${error.stackTraceToString()}")
            } catch (e: IOException) {
                // Nothing more can be done while crashing.
            }
            system?.uncaughtException(thread, error)
        }
    }
}

/** A problem report. The app never sends it: the user reads it, then submits it on GitHub. */
object Report {
    private const val MAX_CRASH = 2500 // Longer links are refused by browsers and GitHub.

    fun crashFile(c: Context) = File(c.filesDir, "last-crash.txt")

    fun text(c: Context, checkResult: String): String {
        val sound = Booster.sound
        val version = c.packageManager.getPackageInfo(c.packageName, 0).versionName
        val problems = Booster.problems.entries.joinToString { "${it.key}: ${it.value}" }.ifEmpty { "none" }
        return """
            |**What went wrong?**
            |(Please describe it here, and which app was playing.)
            |
            |**Phone**
            |- Model: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})
            |- Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), build ${Build.DISPLAY}
            |
            |**Open Booster $version**
            |- On: ${Booster.on}, output: ${Booster.output}
            |- Boost method: ${Booster.engine}, in use: ${Booster.activeEngine ?: "none"}
            |- Boost: ${sound.boost} dB of ${Booster.maxBoost} dB
            |- Equalizer: ${sound.eq.ifEmpty { "flat" }}, bands (Hz): ${Booster.eqBands?.hz ?: "none"}
            |- Equalizer page on: ${sound.eqOn}, bass: ${sound.bass}%, sub-bass: ${sound.subBass}%, virtualizer: ${sound.surround}%
            |- Reported problems: $problems
            |- Loudness check: ${checkResult.ifEmpty { "not run" }}
            |
            |**Last crash**
            |```
            |${lastCrash(c)}
            |```
        """.trimMargin()
    }

    /** A new GitHub issue with the report filled in, or null while the project has no GitHub page. */
    fun issue(c: Context, text: String): Uri? {
        val project = c.getString(R.string.github_project).ifEmpty { return null }
        return Uri.parse("https://github.com/$project/issues/new").buildUpon()
            .appendQueryParameter("title", "Problem on ${Build.MANUFACTURER} ${Build.MODEL}")
            .appendQueryParameter("body", text)
            .build()
    }

    private fun lastCrash(c: Context): String {
        val saved = try {
            crashFile(c).readText().take(MAX_CRASH)
        } catch (e: IOException) {
            null
        }
        return saved ?: systemRecord(c) ?: "none"
    }

    /** Freezes and native crashes, which the app can't record itself. */
    private fun systemRecord(c: Context): String? {
        if (Build.VERSION.SDK_INT < 30) return null
        val bad = mapOf(
            ApplicationExitInfo.REASON_CRASH to "crash",
            ApplicationExitInfo.REASON_CRASH_NATIVE to "native crash",
            ApplicationExitInfo.REASON_ANR to "not responding",
        )
        return c.getSystemService(ActivityManager::class.java)
            .getHistoricalProcessExitReasons(null, 0, 10)
            .firstOrNull { it.reason in bad }
            ?.let { "${Date(it.timestamp)}\n${bad[it.reason]}: ${it.description}" }
    }
}
