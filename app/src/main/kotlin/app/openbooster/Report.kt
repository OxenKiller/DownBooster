// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.res.Configuration
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.net.Uri
import android.os.Build
import java.util.Date
import java.util.Locale

/** A problem report. The app never sends it: the user reads it, then submits it on GitHub. */
object Report {
    fun text(c: Context, checkResult: String): String {
        val sound = Booster.sound
        val version = c.packageManager.getPackageInfo(c.packageName, 0).versionName
        val problems = Booster.problems.entries.joinToString { "${it.key}: ${it.value}" }.ifEmpty { "none" }
        val audio = c.getSystemService(AudioManager::class.java)
        val report = """
            |**What went wrong?**
            |(Please describe it here, and which app was playing.)
            |
            |**Phone**
            |- Model: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})
            |- Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), build ${Build.DISPLAY}
            |
            |**DownBooster $version**
            |- On: ${Booster.on}, output: ${Booster.output}
            |- Boost method: ${Booster.engine}, in use: ${Booster.activeEngine ?: "none"}${if (Booster.sharing) ", shared" else ""}
            |- Boost: ${sound.boost} dB of ${Booster.maxBoost} dB
            |- Equalizer: ${sound.eq.ifEmpty { "flat" }}, bands (Hz): ${Booster.eqBands?.hz ?: "none"}
            |- Equalizer page on: ${sound.eqOn}, bass: ${sound.bass}%, sub-bass: ${sound.subBass}%, virtualizer: ${sound.surround}%, quiet and loud: ${sound.leveling}
            |- Shaping: ${sound.shape}, rests after: ${Comfort.restAfter} min, slow rise: ${Comfort.slowRise}, fuller: ${Comfort.fuller}, clearer: ${Comfort.clearer}, volume: ${Comfort.taken}
            |- Reported problems: $problems
            |- Loudness check: ${checkResult.ifEmpty { "not run" }}
            |- Method that worked before: ${Safety.workedMethod ?: "unknown"}
            |- Balance: ${sound.balance}, single apps: ${Booster.perApp} (sees all apps: ${AppSessions.seesAll(c)}), another equalizer: ${Booster.otherEqualizer != null}
            |- Paused: ${Booster.bypassed}, safe start: ${SafeStart.active}, restricted in the background: ${c.getSystemService(ActivityManager::class.java).isBackgroundRestricted}
            |- Changed settings: ${changed(c)}
            |
            |**Sound of the phone**
            |- Media volume: ${audio.getStreamVolume(AudioManager.STREAM_MUSIC)} of ${audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)}, playing: ${audio.isMusicActive}, mode: ${audio.mode}
            |- Sample rate: ${audio.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)} Hz, buffer: ${audio.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)}
            |- DynamicsProcessing setup: ${Effects.setup ?: "not used yet"}
            |- Effects:
            |${effects()}
            |
            |**Last crash**
            |```
            |${Crashes.all(c).firstOrNull() ?: systemRecord(c) ?: "none"}
            |```
        """.trimMargin()
        return withoutNames(report)
    }

    /** In English, whatever the language of the app is. */
    private fun changed(c: Context): String {
        val words = c.createConfigurationContext(Configuration().apply { setLocale(Locale.ENGLISH) })
        return Catalog.ALL.filter { it.changed(c) }.joinToString { "${words.say(it.title)}: ${it.value(words)}" }.ifEmpty { "none" }
    }

    /** Every effect that the phone offers. Its makers name them, so nothing here is about the user. */
    private fun effects() = try {
        AudioEffect.queryEffects().sortedBy { it.name }.joinToString("\n") { "  - ${it.name} (${it.implementor}, ${it.connectMode})" }
    } catch (e: RuntimeException) {
        "  - can't be listed: $e"
    }

    /** People name headphones after themselves, and such a name could be part of the text of an error. */
    fun withoutNames(text: String) = RuleDevices.all.filter { ':' in it }
        .flatMap { listOf(it.substringAfter(':'), RuleDevices.name(it)) }.distinct().filter { it.length > 2 }.sortedByDescending { it.length }.fold(text) { all, name -> all.replace(name, "(device)") }

    /**
     * An empty new issue, or null while the project has no GitHub page. The report is not part of the
     * link: opening it would already send the text to GitHub.
     */
    fun issue(c: Context): Uri? {
        val project = c.say(R.string.github_project).ifEmpty { return null }
        return Uri.parse("https://github.com/$project/issues/new")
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
