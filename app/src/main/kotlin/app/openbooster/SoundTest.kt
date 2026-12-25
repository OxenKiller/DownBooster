// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.media.AudioDeviceInfo
import android.os.Handler
import android.os.Looper
import kotlin.concurrent.thread

/**
 * A test that plays something and listens to it. Sound is kept in memory only, and only as long as the
 * result needs it. Main thread only.
 */
abstract class SoundTest(context: Context, protected val out: SoundOut, private val onUpdate: () -> Unit) {
    enum class State {
        IDLE, RUNNING, DONE,
        /** The microphone or the output couldn't be used, or something interrupted. */
        FAILED,
        /** The microphone is muted or covered. */
        SILENT,
        /** The room, or too quiet a sound, makes the result useless. */
        UNCLEAR,
        /** Too loud for the microphone. */
        TOO_LOUD,
    }

    var state = State.IDLE
        private set
    val running get() = state == State.RUNNING
    /** Whether the booster stays on. Otherwise it would change what is measured. */
    open val boosted get() = false
    /** Whether it is about the phone's own speaker, and makes no sense or is too loud on anything else. */
    open val speakerOnly get() = false

    protected val handler = Handler(Looper.getMainLooper())
    private val microphone = Microphone(context)
    private var session = 0
    /** Finished playing, but still working out the result. */
    private var concluding = false

    /** Nothing else may be playing any more. */
    fun start() {
        stop()
        if (!out.quietOthers()) return finish(State.FAILED)
        state = State.RUNNING
        val id = session
        microphone.start({ block, time ->
            val copy = block.copyOf()
            handler.post { if (id == session) heard(copy, time) }
        }) { finish(State.FAILED) }
        begin()
        onUpdate()
    }

    /** Without a result. */
    fun stop() {
        if (running) end(State.IDLE)
    }

    /** The sound ended although this test didn't ask for that. */
    fun interrupted() {
        if (running && !concluding) finish(State.FAILED)
    }

    protected fun finish(state: State) {
        end(state)
        onUpdate()
    }

    private fun end(state: State) {
        this.state = state
        concluding = false
        session++
        handler.removeCallbacksAndMessages(null)
        microphone.stop()
        out.stop()
        clean()
    }

    /** Works out the result with [work] on another thread, with the microphone off, and [then] ends with a state. */
    protected fun <T> conclude(work: () -> T, then: (T) -> State) {
        concluding = true
        microphone.stop()
        out.stop()
        val id = ++session
        thread(name = "result") {
            val result = work()
            handler.post { if (id == session) finish(then(result)) }
        }
    }

    protected fun update() = onUpdate()

    protected fun play(wave: Wave, device: AudioDeviceInfo? = null) = out.play(wave, device = device).also {
        if (!it) finish(State.FAILED)
    }

    protected fun after(ms: Long, action: () -> Unit) {
        handler.postDelayed(action, ms)
    }

    protected abstract fun begin()
    /** Gets each tenth of a second, and when it began in the time of [System.nanoTime]. */
    protected abstract fun heard(block: ShortArray, time: Long)
    /** Puts back what the test changed. */
    protected open fun clean() {}

    protected companion object {
        /** How long to listen to the room first. */
        const val ROOM_MS = 1500L
    }
}
