// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.DecelerateInterpolator
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * A small round button that stays above other apps while the booster is on.
 * Tap for the panel, drag to move it, or hold and slide up or down to change the boost.
 * Meanwhile two circles show at the bottom; letting go there hides the button or turns it off.
 */
class FloatingButton(private val base: Context) {
    private var context: Context = base
    private val windows = base.getSystemService(WindowManager::class.java)
    private val prefs = base.applicationContext.getSharedPreferences("floating", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val panel = Panel(base, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY) { refresh() }
    private var look = emptyList<Any>()
    private var view: TextView? = null
    private var guide: LevelBar? = null
    private val fade = Runnable {
        val alpha = Controls.floatIdle / 100f
        if (Stillness.wanted()) view?.alpha = alpha else view?.animate()?.alpha(alpha)?.setDuration(120)?.start()
    }

    private val places = FloatPlaces(base, prefs, handler) { goHome() }

    /** Glides the button to the side of the screen. */
    private var glide: ValueAnimator? = null

    @SuppressLint("RtlHardcoded") // Places are counted from the left, whatever the language.
    private val place = params(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        x = homeX
        y = homeY
    }

    /** Of the screen as it is turned now, which [context] may not know. */
    private val screen get() = base.resources.displayMetrics
    /** It always rests at a side, and the right one is somewhere else after the phone was turned. */
    private val homeX get() = if (places.x > 0) maxOf(0, screen.widthPixels - dp(SIZE)) else 0
    private val homeY get() = places.y.coerceIn(0, maxOf(0, screen.heightPixels - dp(SIZE)))

    /** After the screen changed its shape. */
    fun turned() {
        panel.hide()
        goHome()
    }

    private fun params(flags: Int) = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT,
    ).apply { windowAnimations = if (Stillness.wanted()) 0 else R.style.PopMotion }

    /** Shows, updates or removes the button to match the current state. */
    fun refresh() {
        if (PageActivity.visible) hidden = false
        if (!Booster.on || !Booster.floating || hidden || PageActivity.visible || !allowed(base)) {
            panel.hide()
            return removeButton()
        }
        if (panel.showing) return removeButton()
        val wanted = listOf(Theme.key(base), Options.panelColor, Controls.floatShape, Controls.floatPerApp)
        if (wanted != look) { // The colours were changed: build it again.
            removeButton()
            look = wanted
            context = Theme.wrap(base, Part.Place.FLOAT)
        }
        showLevel(view ?: create() ?: return)
    }

    private fun showLevel(shown: TextView) {
        val boost = Booster.sound.boost
        shown.text = if (Booster.bypassed) context.say(R.fraction.off)
        else if (boost % 1 == 0f) "+${boost.toInt()}" else "+%.1f".format(context.resources.configuration.locales[0], boost)
        shown.contentDescription = context.say(R.string.floating_button) + ", " + BoosterService.levelText(context)
        guide?.let(::update)
    }

    fun remove() {
        panel.hide()
        removeButton()
    }

    private fun removeButton() {
        touched = false
        places.stop()
        handler.removeCallbacksAndMessages(null)
        showGuide(false)
        showTargets(false)
        glide?.cancel()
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
                shape = if (Controls.floatShape == FloatShape.CIRCLE) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
                val round = size / 2f
                when (Controls.floatShape) {
                    FloatShape.CIRCLE -> Unit
                    FloatShape.ROUNDED -> cornerRadius = size * 0.3f
                    FloatShape.SQUARE -> cornerRadius = size * 0.08f
                    // Round but for the lower right corner, clockwise from the upper left.
                    FloatShape.DROP -> cornerRadii = floatArrayOf(round, round, round, round, size * 0.08f, size * 0.08f, round, round)
                }
                setColor(context.themeColor(R.attr.obBackground))
                setStroke(dp(2), edge)
            }
            setOnClickListener {
                panel.show(left = place.x < screen.widthPixels / 2 - size / 2)
                refresh()
            }
            setOnTouchListener(Touch())
            accessibilityDelegate = actions
            // Otherwise a drag from the edge of the screen can turn into Android's back gesture.
            if (Build.VERSION.SDK_INT >= 29) systemGestureExclusionRects = listOf(Rect(0, 0, size, size))
        }
        place.x = homeX
        place.y = homeY
        place.windowAnimations = if (Stillness.wanted()) 0 else R.style.PopMotion // It may have changed since the last time.
        return try {
            windows.addView(new, place)
            view = new
            wake()
            places.start()
            new
        } catch (e: RuntimeException) {
            Log.w("OpenBooster", "Floating button refused", e) // Permission removed just now.
            null
        }
    }

    /** A finger is on it. */
    private var touched = false

    /** To where it belongs, after another app came to the front. */
    private fun goHome() {
        if (view == null || touched) return
        glide?.cancel()
        moveTo(homeX, homeY)
    }

    private fun moveTo(x: Int, y: Int) {
        val window = view ?: return
        // Without its real size, which it only has after the first layout, it could end up outside.
        place.x = x.coerceIn(0, maxOf(0, screen.widthPixels - maxOf(window.width, dp(SIZE))))
        place.y = y.coerceIn(0, maxOf(0, screen.heightPixels - maxOf(window.height, dp(SIZE))))
        windows.updateViewLayout(window, place)
    }

    /** Lets screen readers change the boost without holding and sliding. */
    private val actions = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.louder, context.say(R.fraction.louder)))
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.quieter, context.say(R.fraction.quieter)))
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.hide, context.say(R.string.floating_hide)))
            info.addAction(AccessibilityNodeInfo.AccessibilityAction(R.id.remove, context.say(R.string.floating_off)))
        }

        override fun performAccessibilityAction(host: View, action: Int, args: android.os.Bundle?): Boolean {
            when (action) {
                R.id.louder -> Booster.setBoost(base, Booster.sound.boost + Options.stepDb)
                R.id.quieter -> Booster.setBoost(base, Booster.sound.boost - Options.stepDb)
                R.id.hide -> discard(DropTarget.Kind.HIDE)
                R.id.remove -> discard(DropTarget.Kind.OFF)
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

    private val targets = mutableListOf<DropTarget>()
    private var over: DropTarget? = null

    /** The circles to drop the button on: one hides it for now, one turns it off. They never take touches. */
    @SuppressLint("RtlHardcoded")
    private fun showTargets(show: Boolean) {
        over = null
        if (!show) {
            targets.forEach(windows::removeView)
            return targets.clear()
        }
        if (targets.isNotEmpty()) return
        val screen = Screen()
        val accent = Theme.exact(context, Part.FLOAT_EDGE) ?: PanelLook.accent(context)
        DropTarget.Kind.entries.forEachIndexed { i, kind ->
            val new = DropTarget(context, kind, screen.binSize, accent)
            val at = params(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            ).apply {
                gravity = Gravity.TOP or Gravity.LEFT
                width = new.fullWidth
                height = new.fullHeight
                x = screen.width / 2 - if (i == 0) width else 0
                y = screen.binMiddle - new.middleY
                // Measured on the whole screen, whatever bars and cutouts this phone has.
                if (Build.VERSION.SDK_INT >= 30) {
                    fitInsetsTypes = 0
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            try {
                windows.addView(new, at)
                targets += new
            } catch (e: RuntimeException) {
                Log.w("OpenBooster", "Target refused", e)
            }
        }
    }

    /** The whole screen in its current rotation, and where the circles fit on it. */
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

    /** Lights up the target that the finger is on or near, and returns it. */
    private fun findTarget(x: Float, y: Float): DropTarget? {
        fun distance(target: DropTarget): Float {
            val at = IntArray(2).also(target::getLocationOnScreen)
            return hypot(x - at[0] - target.width / 2f, y - at[1] - target.middleY)
        }
        val near = targets.minByOrNull(::distance)?.takeIf { distance(it) < it.width * 0.6f }
        if (near != over) {
            over = near
            targets.forEach { it.lit = it == near }
            if (near != null) view?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
        return near
    }

    /** Takes the button away, for now or for good. The booster stays on. */
    private fun discard(kind: DropTarget.Kind) {
        if (kind == DropTarget.Kind.OFF) Booster.changeSettings(floating = false) else {
            hidden = true
            refresh()
        }
        val text = if (kind == DropTarget.Kind.OFF) R.string.floating_removed else R.string.floating_hidden
        Toast.makeText(context, context.say(text), Toast.LENGTH_LONG).show()
    }

    private fun update(bar: LevelBar) {
        bar.max = Booster.maxBoost * 2
        bar.value = (Booster.sound.boost * 2).roundToInt()
        bar.text = context.boostTexts(Booster.sound.boost).first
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
        private var downAt = 0L
        /** Waits to see whether a second tap follows. */
        private var waiting: Runnable? = null
        /** This touch came soon enough after a tap to be the second one. */
        private var second = false
        private val hold = Runnable {
            sliding = true
            fromBoost = Booster.sound.boost
            if (Booster.bypassed) Booster.compare(false)
            view?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            handler.removeCallbacks(fade)
            showGuide(true)
            showTargets(true)
        }

        @SuppressLint("ClickableViewAccessibility") // Taps go through performClick().
        override fun onTouch(v: View, event: MotionEvent): Boolean {
            val dx = event.rawX - startX
            val dy = event.rawY - startY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    second = waiting != null
                    waiting?.let(handler::removeCallbacks) // Decided by when the finger comes, not by when it goes.
                    waiting = null
                    glide?.cancel() // Caught on its way.
                    touched = true
                    downAt = event.eventTime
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
                    sliding -> if (reached(event) == null) slide(-dy)
                    dragging -> {
                        reached(event)
                        moveTo(fromX + dx.toInt(), fromY + dy.toInt())
                    }
                    abs(dx) > slop || abs(dy) > slop -> {
                        handler.removeCallbacks(hold)
                        dragging = true
                        showTargets(true)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(hold)
                    val tap = !sliding && !dragging && event.actionMasked == MotionEvent.ACTION_UP
                    // After a quick flick this can be the first event there.
                    val drop = if (event.actionMasked == MotionEvent.ACTION_UP) reached(event)?.kind else null
                    if (sliding) showGuide(false)
                    showTargets(false)
                    touched = false
                    val flick = if (dragging && drop == null) flicked(event, dx, dy) else 0
                    if (flick != 0) {
                        moveTo(fromX, fromY)
                        QuickPresets.step(base, flick)
                    } else if (dragging) {
                        if (drop != null) moveTo(fromX, fromY) // Where it comes back.
                        settle(glides = drop == null && !Stillness.wanted())
                    }
                    sliding = false
                    dragging = false
                    wake()
                    if (drop != null) discard(drop) else if (tap) tapped(v)
                }
            }
            return true
        }

        /** With something to do on a double tap, a single one has to wait for it. */
        private fun tapped(v: View) {
            val action = Controls.floatDouble
            when {
                action == QuickAction.NONE -> v.performClick()
                second -> action.run(base)
                else -> waiting = Runnable {
                    waiting = null
                    v.performClick()
                }.also { handler.postDelayed(it, ViewConfiguration.getDoubleTapTimeout().toLong()) }
            }
        }

        /** 1 for a quick swipe away from the side of the screen, -1 for one towards it, or 0. */
        private fun flicked(event: MotionEvent, dx: Float, dy: Float): Int {
            if (!Controls.floatSwipe || event.actionMasked != MotionEvent.ACTION_UP) return 0
            if (event.eventTime - downAt > FLICK_MS || abs(dx) < dp(FLICK_DP) || abs(dx) < abs(dy) * 2) return 0
            val onLeft = fromX < screen.widthPixels / 2
            return if (onLeft == dx > 0) 1 else -1
        }

        private fun reached(event: MotionEvent): DropTarget? {
            val was = over
            val now = findTarget(event.rawX, event.rawY)
            if (sliding && now != null && was == null) Booster.setBoost(base, fromBoost) // The way there was not meant as quieter.
            return now
        }

        /** Half a dB for every few millimetres, up for louder. */
        private fun slide(up: Float) {
            val db = ((fromBoost + up / dp(DP_PER_DB)) * 2).roundToInt() / 2f
            if (db.coerceAtLeast(0f) == Booster.sound.boost) return
            Booster.setBoost(base, db)
            view?.let(::showLevel) // At once, while the service waits for a pause in the changes.
        }

        /** Rests at the nearer side, out of the way. */
        private fun settle(glides: Boolean) {
            val width = screen.widthPixels
            val button = view?.width ?: return
            val from = place.x
            val to = if (from + button / 2 < width / 2) 0 else maxOf(0, width - button)
            places.save(to, place.y)
            if (!glides || from == to) return moveTo(to, place.y)
            glide = ValueAnimator.ofInt(from, to).apply {
                duration = 90
                interpolator = DecelerateInterpolator(1.5f)
                addUpdateListener { moveTo(it.animatedValue as Int, place.y) }
                start()
            }
        }
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()

    companion object {
        /** Dropped on the ×: stays away until the app is opened again. */
        private var hidden = false
        private const val SIZE = 52
        private const val HOLD_MS = 300L
        private const val FLICK_MS = 250L
        private const val FLICK_DP = 32
        private const val DP_PER_DB = 14

        fun allowed(c: Context) = Settings.canDrawOverlays(c)
    }
}
