// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.view.Choreographer

/**
 * Runs [action] just before the next picture is drawn, however often it is called until then. Drawing
 * anything more often than the screen shows it is wasted.
 */
class NextFrame(private val action: () -> Unit) : () -> Unit, Choreographer.FrameCallback {
    private var pending = false

    override fun invoke() {
        if (pending) return
        pending = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    override fun doFrame(time: Long) {
        pending = false
        action()
    }

    fun cancel() {
        if (pending) Choreographer.getInstance().removeFrameCallback(this)
        pending = false
    }
}
