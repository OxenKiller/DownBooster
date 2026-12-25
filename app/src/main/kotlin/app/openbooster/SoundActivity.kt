// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.view.WindowManager
import kotlin.concurrent.thread

/**
 * A screen that makes sounds itself: one at a time, only while it is open, and without the booster, so that
 * they are never louder than they were made.
 */
abstract class SoundActivity : PageActivity() {
    protected val out by lazy { SoundOut(this, onEnd = ::ended) }
    /** Which control started what is playing, or null. */
    protected var sounding: Any? = null
        private set
    /** What plays, as long as [sounding] says so. */
    protected var wave: Wave? = null
        private set
    private var test: SoundTest? = null
    private val busy get() = sounding != null || test?.running == true
    /** We switched the booster off, so we have to switch it on again. */
    private var bypassing = false
    /** What to do once it is silent. */
    private var next: (() -> Unit)? = null
    /** Counts what was asked for, so that a sound that takes a while to make can come too late. */
    private var asked = 0
    /** Waits for the microphone permission. */
    private var waiting: SoundTest? = null

    protected fun play(what: Any, wave: Wave, quick: Boolean = false) {
        if (silentVolume()) return
        asked++
        next = null
        sounding = null
        test?.stop()
        bypass()
        this.wave = wave
        if (out.play(wave, quick)) sounding = what else {
            toast(R.string.tools_failed)
            settle()
        }
        show()
    }

    /** Plays what [make] needs a moment for. */
    protected fun playLater(what: Any, make: () -> Wave) = prepare(make) { play(what, it) }

    protected fun <T> prepare(make: () -> T, then: (T) -> Unit) {
        val id = ++asked
        thread(name = "prepare") {
            val made = make()
            handler.post { if (id == asked && started) then(made) }
        }
    }

    protected fun start(test: SoundTest) {
        when {
            silentVolume() -> return
            test.speakerOnly && Booster.output != Output.SPEAKER -> return toast(R.string.check_needs_speaker)
            test.boosted && !Booster.on -> return toast(R.string.tools_needs_booster)
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED -> {
                waiting = test
                return requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), ASK_MICROPHONE)
            }
        }
        stopSound()
        val begin = {
            this.test = test
            if (!test.boosted) bypass()
            test.start()
        }
        // The booster must not come back while the last sound can still be heard.
        if (out.active) next = begin else begin()
    }

    protected fun stopSound() {
        asked++
        next = null
        sounding = null
        test?.stop()
        out.stop()
        settle()
        if (started) show()
    }

    /** For the tests, whenever something about them has changed. */
    protected fun testChanged() {
        settle()
        if (started) show()
    }

    private fun ended(failed: Boolean) {
        val what = sounding
        sounding = null
        test?.interrupted()
        settle()
        if (failed && started) toast(R.string.tools_failed)
        next?.let {
            next = null
            if (started) it()
        }
        if (started) {
            if (what != null) ended(what)
            show()
        }
        if (!busy && !out.active) out.stop() // Lets other apps go on, as nothing follows.
    }

    /** The sound of [what] has ended without [stopSound]. */
    protected open fun ended(what: Any) {}

    private fun silentVolume() = (audio.getStreamVolume(AudioManager.STREAM_MUSIC) == 0).also { if (it) toast(R.string.check_needs_volume) }

    private fun bypass() {
        if (!Booster.on || Booster.bypassed) return
        bypassing = true
        Booster.compare(true)
    }

    /** Only once it is silent, as our sound would get louder otherwise. */
    private fun settle() {
        if (!bypassing || out.active || test?.running == true) return
        bypassing = false
        Booster.resumeSlowly()
    }

    override fun show() {
        val running = test?.takeIf { it.running }
        when {
            running == null -> if (sounding != null) bypass() // The booster may have been turned on meanwhile.
            running.speakerOnly && Booster.output != Output.SPEAKER || running.boosted && !Booster.on -> running.interrupted()
            !running.boosted -> bypass()
        }
        if (busy) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.show()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        if (code != ASK_MICROPHONE) return
        val test = waiting ?: return
        waiting = null
        if (results.isEmpty()) return // The question was interrupted, not answered.
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) start(test) else toast(R.string.check_no_permission)
    }

    override fun onStop() {
        stopSound()
        super.onStop()
    }

    private companion object {
        /** Not 0, which the question about notifications uses. */
        const val ASK_MICROPHONE = 1
    }
}
