// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * A small round button that stays above other apps while the booster is on.
 * Tap for the panel, drag to move it, or hold and slide up or down to change the boost.
 * Meanwhile a × shows at the bottom; letting go there removes the button.
 */
class FloatingButton(private val base: Context) {
    private var context: Context = base
    private val windows = base.getSystemService(WindowManager::class.java)
    private val prefs = base.getSharedPreferences("floating", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val panel = Panel(base, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY) { refresh() }
    private var look = emptyList<Any>()
    private var view: TextView? = null
    private var guide: LevelBar? = null
    private val fade = Runnable { view?.animate()?.alpha(0.6f)?.setDuration(300)?.start() }

    private val place = params(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        x = prefs.getInt("x", 0)
        y = prefs.getInt("y", 400)
    }

    private fun params(flags: Int) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT,
    )

    /** Shows, updates or removes the button to match the current state. */
    fun refresh() {
        if (!Booster.on || !Booster.floating || PageActivity.visible || !allowed(base)) {
            panel.hide()
            return removeButton()
        }
        if (panel.showing) return removeButton()
        val wanted = listOf(Theme.key(base), Options.panelColor)
        if (wanted != look) { // The colours were changed: build it again.
            removeButton()
            look = wanted
            context = Theme.wrap(base, Part.Place.FLOAT)
        }
        val shown = view ?: create() ?: return
        val boost = Booster.sound.boost
        shown.text = if (Booster.bypassed) context.getString(R.string.off)
        else if (boost % 1 == 0f) "+${boost.toInt()}" else "+%.1f".format(boost)
        shown.contentDescription = context.getString(R.string.floating_button) + ", " + BoosterService.levelText(context)
        guide?.let(::update)
    }

    fun remove() {
        panel.hide()
        removeButton()
    }

    private fun removeButton() {
        handler.removeCallbacksAndMessages(null)
        showGuide(false)
        showBin(false)
        view?.let(windows::removeView)
        view = null
    }

    @SuppressLint("ClickableViewAccessibility") // Taps go through performClick().
    private fun create(): TextView? {
        val size = dp(SIZE)
        val edge = Theme.exact(context, Part.FLOAT_EDGE) ?: PanelLook.accent(context)
        val new = TextView(context).apply {
            width = size
            height = size
            gravity = Gravity.CENTER
            textSize = 15f
            setTextColor(Theme.exact(context, Part.FLOAT_TEXT) ?: edge)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(context.themeColor(R.attr.obBackground))
                setStroke(dp(2), edge)
            }
            setOnClickListener {
                panel.show(left = place.x < resources.displayMetrics.widthPixels / 2 - size / 2)
                refresh()
            }
            setOnTouchListener(Touch())
            accessibilityDelegate = actions
        }
        return try {
            windows.addView(new, place)
            view = new
            wake()
            new
        } catch (e: RuntimeException) {
            Log.w("OpenBooster", "Floating button refused", e) // Permission removed just now.
            null
        }
    }

    /** Lets screen readers change the boost without holding and sliding. */
    private val actions = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.louder, context.getString(R.string.louder)))
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.quieter, context.getString(R.string.quieter)))
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.remove, context.getString(R.string.floating_remove)))
        }

        override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
            when (action) {
                R.id.louder -> Booster.setBoost(base, Booster.sound.boost + Options.stepDb)
                R.id.quieter -> Booster.setBoost(base, Booster.sound.boost - Options.stepDb)
                R.id.remove -> discard()
                else -> return super.performAccessibilityAction(host, action, args)
            }
            return true
        }
    }

    private fun wake() {
        handler.removeCallbacks(fade)
        view?.animate()?.cancel()
        view?.alpha = 1f
        handler.postDelayed(fade, 3000)
    }

    /** The tall bar beside the button while sliding. It never takes touches. */
    private fun showGuide(show: Boolean) {
        if (!show) {
            guide?.let(windows::removeView)
            guide = null
            return
        }
        val button = view ?: return
        val new = LevelBar(context, Theme.exact(context, Part.FLOAT_EDGE) ?: PanelLook.accent(context))
        val screen = context.resources.displayMetrics
        val at = params(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE).apply {
            gravity = place.gravity
            width = dp(60)
            height = dp(220)
            x = if (place.x < screen.widthPixels / 2) place.x + button.width + dp(24) else place.x - dp(60 + 24)
            y = (place.y + button.height / 2 - height / 2).coerceIn(0, maxOf(0, screen.heightPixels - height))
        }
        try {
            windows.addView(new, at)
            guide = new
            update(new)
        } catch (e: RuntimeException) {
            Log.w("OpenBooster", "Guide refused", e)
        }
    }

    private var bin: TextView? = null
    private var overBin = false

    /** The × to drop the button on. It never takes touches. */
    private fun showBin(show: Boolean) {
        overBin = false
        if (!show) {
            bin?.let(windows::removeView)
            bin = null
            return
        }
        if (bin != null) return
        val screen = Screen()
        val size = screen.binSize * 5 / 4 // Room to grow.
        val new = TextView(context).apply {
            text = "×"
            setTextSize(TypedValue.COMPLEX_UNIT_PX, screen.binSize * 0.55f)
            gravity = Gravity.CENTER
            includeFontPadding = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO // There is an action for it.
        }
        val at = params(
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            width = size
            height = size
            x = (screen.width - size) / 2
            y = screen.binMiddle - size / 2
            // Measured on the whole screen, whatever bars and cutouts this phone has.
            if (Build.VERSION.SDK_INT >= 30) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        try {
            windows.addView(new, at)
            bin = new
            light(false)
        } catch (e: RuntimeException) {
            Log.w("OpenBooster", "Bin refused", e)
        }
    }

    private fun light(on: Boolean) {
        val shown = bin ?: return
        val accent = Theme.exact(context, Part.FLOAT_EDGE) ?: PanelLook.accent(context)
        shown.setTextColor(if (on) Colors.strongest(accent) else context.themeColor(R.attr.obText))
        // The circle has room to grow within its window.
        shown.background = InsetDrawable(GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            // See-through, so that what is below can still be recognized.
            setColor((if (on) accent else context.themeColor(R.attr.obBackground)) and 0xFFFFFF or ((if (on) 0xE6 else 0xA6) shl 24))
            setStroke(dp(2), accent and 0xFFFFFF or (0xCC shl 24))
        }, if (on) 0 else shown.layoutParams.width / 10)
    }

    /** The whole screen in its current rotation, and where the × fits on it. */
    private inner class Screen {
        val width: Int
        val height: Int
        /** Height of the navigation bar or gesture line. */
        private val bar: Int

        init {
            if (Build.VERSION.SDK_INT >= 30) {
                val all = windows.maximumWindowMetrics
                width = all.bounds.width()
                height = all.bounds.height()
                bar = all.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
            } else {
                val real = DisplayMetrics()
                val usable = DisplayMetrics()
                @Suppress("DEPRECATION")
                windows.defaultDisplay.run {
                    getRealMetrics(real)
                    getMetrics(usable)
                }
                width = real.widthPixels
                height = real.heightPixels
                bar = if (height > width) (height - usable.heightPixels).coerceAtMost(dp(56)) else 0
            }
        }

        /** About as large as an app icon. */
        val binSize = (minOf(width, height) * 0.147f).toInt().coerceIn(dp(56), dp(88))
        /** In line with the bottom row of a home screen, but never on the navigation bar. */
        val binMiddle = height - maxOf((height * 0.083f).toInt(), bar + dp(8) + binSize / 2)
    }

    /** Whether the finger is on or near the ×, which lights up then. */
    private fun checkBin(x: Float, y: Float): Boolean {
        val shown = bin ?: return false
        val at = IntArray(2).also(shown::getLocationOnScreen)
        val near = hypot(x - at[0] - shown.width / 2f, y - at[1] - shown.height / 2f) < shown.width * 0.75f
        if (near != overBin) {
            overBin = near
            light(near)
            if (near) view?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
        return near
    }

    /** Takes the button away but leaves the booster on. */
    private fun discard() {
        Booster.changeSettings(floating = false)
        Toast.makeText(context, R.string.floating_removed, Toast.LENGTH_LONG).show()
    }

    private fun update(bar: LevelBar) {
        bar.max = Booster.maxBoost * 2
        bar.value = (Booster.sound.boost * 2).roundToInt()
        bar.text = context.getString(R.string.db, Booster.sound.boost)
    }

    private inner class Touch : View.OnTouchListener {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var startX = 0f
        private var startY = 0f
        private var fromX = 0
        private var fromY = 0
        private var fromBoost = 0f
        private var dragging = false
        private var sliding = false
        private val hold = Runnable {
            sliding = true
            fromBoost = Booster.sound.boost
            if (Booster.bypassed) Booster.compare(false)
            view?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            handler.removeCallbacks(fade)
            showGuide(true)
            showBin(true)
        }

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
                    sliding = false
                    wake()
                    handler.postDelayed(hold, HOLD_MS)
                }
                MotionEvent.ACTION_MOVE -> when {
                    sliding -> if (!reached(event)) slide(v, -dy)
                    dragging -> {
                        reached(event)
                        moveTo(fromX + dx.toInt(), fromY + dy.toInt())
                    }
                    abs(dx) > slop || abs(dy) > slop -> {
                        handler.removeCallbacks(hold)
                        dragging = true
                        showBin(true)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(hold)
                    val tap = !sliding && !dragging && event.actionMasked == MotionEvent.ACTION_UP
                    // After a quick flick this can be the first event there.
                    val drop = event.actionMasked == MotionEvent.ACTION_UP && reached(event)
                    if (sliding) showGuide(false)
                    showBin(false)
                    if (dragging) {
                        if (drop) moveTo(fromX, fromY) // Where it comes back.
                        settle()
                    }
                    sliding = false
                    dragging = false
                    wake()
                    if (drop) discard() else if (tap) v.performClick()
                }
            }
            return true
        }

        private fun reached(event: MotionEvent): Boolean {
            val was = overBin
            val now = checkBin(event.rawX, event.rawY)
            if (sliding && now && !was) Booster.setBoost(base, fromBoost) // The way to the × was not meant as quieter.
            return now
        }

        /** Half a dB for every few millimetres, up for louder. */
        private fun slide(v: View, up: Float) {
            val db = ((fromBoost + up / dp(DP_PER_DB)) * 2).roundToInt() / 2f
            val before = Booster.sound.boost
            if (db.coerceAtLeast(0f) == before) return
            Booster.setBoost(base, db)
            if (Booster.sound.boost != before && Booster.vibration > 0) v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }

        private fun moveTo(x: Int, y: Int) {
            val window = view ?: return
            val screen = context.resources.displayMetrics
            place.x = x.coerceIn(0, maxOf(0, screen.widthPixels - window.width))
            place.y = y.coerceIn(0, maxOf(0, screen.heightPixels - window.height))
            windows.updateViewLayout(window, place)
        }

        /** Rests at the nearer side, out of the way. */
        private fun settle() {
            val width = context.resources.displayMetrics.widthPixels
            val button = view?.width ?: return
            moveTo(if (place.x + button / 2 < width / 2) 0 else width, place.y)
            prefs.edit().putInt("x", place.x).putInt("y", place.y).apply()
        }
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    companion object {
        private const val SIZE = 52
        private const val HOLD_MS = 300L
        private const val DP_PER_DB = 14

        fun allowed(c: Context) = Settings.canDrawOverlays(c)
    }
}
