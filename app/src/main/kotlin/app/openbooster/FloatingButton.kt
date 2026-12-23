// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.abs

/** A small control that stays above other apps while the booster is on. Drag to move, tap to open. */
class FloatingButton(private val base: Context) {
    private var style = Theme.style(base)
    private var context = ContextThemeWrapper(base, style)
    private val windows = context.getSystemService(WindowManager::class.java)
    private val prefs = context.getSharedPreferences("floating", Context.MODE_PRIVATE)
    private var view: View? = null

    private val place = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = prefs.getInt("x", 0)
        y = prefs.getInt("y", 400)
    }

    /** Shows, updates or removes the button to match the current state. */
    fun refresh() {
        if (!Booster.on || !Booster.floating || MainActivity.visible || !allowed(context)) return remove()
        if (Theme.style(base) != style) { // The theme was changed: build it again.
            remove()
            style = Theme.style(base)
            context = ContextThemeWrapper(base, style)
        }
        val shown = view ?: create() ?: return
        shown.findViewById<TextView>(R.id.float_level).text =
            if (Booster.bypassed) context.getString(R.string.paused) else context.getString(R.string.db, Booster.sound.boost)
    }

    fun remove() {
        view?.let(windows::removeView)
        view = null
    }

    @SuppressLint("InflateParams") // A window has no parent view.
    private fun create(): View? {
        val new = LayoutInflater.from(context).inflate(R.layout.floating, null)
        fun click(id: Int, action: () -> Unit) = new.findViewById<View>(id).setOnClickListener { action() }
        click(R.id.float_down) { BoosterService.send(context, BoosterService.DOWN) }
        click(R.id.float_up) { BoosterService.send(context, BoosterService.UP) }
        click(R.id.float_off) { BoosterService.send(context, BoosterService.OFF) }
        click(R.id.float_open) {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        val level = new.findViewById<View>(R.id.float_level)
        level.setOnClickListener {
            val controls = new.findViewById<View>(R.id.float_controls)
            controls.visibility = if (controls.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        level.setOnTouchListener(Drag())
        return try {
            windows.addView(new, place)
            new.also { view = it }
        } catch (e: RuntimeException) {
            Log.w("OpenBooster", "Floating button refused", e) // Permission removed just now.
            null
        }
    }

    /** Moves the window with the finger; anything shorter than a drag stays a click. */
    private inner class Drag : View.OnTouchListener {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var startX = 0f
        private var startY = 0f
        private var fromX = 0
        private var fromY = 0
        private var dragging = false

        override fun onTouch(v: View, event: MotionEvent): Boolean {
            val dx = event.rawX - startX
            val dy = event.rawY - startY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    fromX = place.x
                    fromY = place.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(dx) > slop || abs(dy) > slop) dragging = true
                    if (dragging) moveTo(fromX + dx.toInt(), fromY + dy.toInt())
                }
                MotionEvent.ACTION_UP ->
                    if (dragging) prefs.edit().putInt("x", place.x).putInt("y", place.y).apply() else v.performClick()
            }
            return true
        }

        private fun moveTo(x: Int, y: Int) {
            val window = view ?: return
            val screen = context.resources.displayMetrics
            place.x = x.coerceIn(0, maxOf(0, screen.widthPixels - window.width))
            place.y = y.coerceIn(0, maxOf(0, screen.heightPixels - window.height))
            windows.updateViewLayout(window, place)
        }
    }

    companion object {
        fun allowed(c: Context) = Settings.canDrawOverlays(c)
    }
}
