// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.SeekBar
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A knob turned by circling a finger. It follows the movement, not the position, so
 * touching it by accident never makes the volume jump.
 */
class KnobView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    /** Number of steps from the lowest to the highest value. */
    var max = 100
        set(value) { if (field != value) { field = value; invalidate() } }
    var value = 0
        set(new) { if (field != new) { field = new; invalidate() } }
    /** Shown in the middle and read aloud. */
    var text = ""
        set(new) {
            if (field == new) return
            field = new
            tell()
            invalidate()
        }
    /** Small, below [text]. */
    var smallText = ""
        set(new) { if (field != new) { field = new; tell(); invalidate() } }
    /** Instead of the color of the bass dials. */
    var accent: Int? = Theme.exact(context, Part.DIALS)
        set(new) { if (field != new) { field = new; invalidate() } }
    var lit = true
        set(new) { if (field != new) { field = new; invalidate() } }
    /** From this step on, the knob feels heavier: it needs twice as long a turn and vibrates harder. */
    var heavyFrom = Int.MAX_VALUE
    var onTurn: (Int) -> Unit = {}
    var onRelease: () -> Unit = {}

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val body = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private var lastAngle = 0f
    private var position = 0f
    private var startX = 0f
    private var startY = 0f
    private var turning = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    init {
        isFocusable = true
        isClickable = true
    }

    private val spoken get() = if (smallText.isEmpty()) text else "$text, $smallText"

    private fun tell() {
        if (Build.VERSION.SDK_INT >= 30) stateDescription = spoken
    }

    private val painter = Looks.knob.takeIf { it != KnobStyle.PLAIN }?.let { KnobPainter(context, it) }

    private var beat = 0f
    private var beatAt = 0L

    /** Swells a little and shrinks back, in time with the music. */
    fun pulse(strength: Float) {
        beat = strength
        beatAt = SystemClock.uptimeMillis()
        invalidate()
    }

    private fun swelling(): Float {
        if (beat == 0f) return 1f
        val left = beat * exp(-(SystemClock.uptimeMillis() - beatAt) / 120f)
        if (left < 0.02f) beat = 0f
        postInvalidateOnAnimation()
        return 1 + 0.045f * left
    }

    private val radius get() = min(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom) / 2f * 0.95f

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height / 2f
        val r = radius * swelling()
        val on = lit && isEnabled
        val color = if (on) accent ?: context.themeColor(R.attr.obAccent) else context.themeColor(R.attr.obTextDim)
        val part = if (max == 0) 0f else value.toFloat() / max
        val track = context.themeColor(R.attr.obTrack)
        if (painter != null) painter.draw(canvas, x, y, r, part, color, on) else {
            ring.strokeWidth = r * 0.055f
            for (i in 0..MARKS) {
                ring.color = if (on && i > 0 && i <= part * MARKS + 0.01f) color else track
                line(canvas, START + SWEEP * i / MARKS, r * 0.9f, r * 1.02f)
            }
            body.color = track
            canvas.drawCircle(x, y, r * 0.74f, body)
            ring.color = color
            ring.strokeWidth = r * 0.09f
            line(canvas, START + SWEEP * part, r * 0.5f, r * 0.63f)
        }
        letters.color = painter?.ink ?: context.themeColor(if (on) R.attr.obText else R.attr.obTextDim)
        letters.textSize = r * 0.3f
        letters.textSize *= min(1f, r * 0.85f / letters.measureText(text).coerceAtLeast(1f))
        canvas.drawText(text, x, y - (letters.ascent() + letters.descent()) / 2, letters)
        if (smallText.isNotEmpty()) {
            letters.color = painter?.smallInk ?: context.themeColor(R.attr.obTextDim)
            letters.textSize = r * 0.13f
            canvas.drawText(smallText, x, y + r * 0.34f, letters)
        }
        if (isFocused && !isInTouchMode) {
            ring.strokeWidth = r * 0.04f
            ring.color = context.themeColor(R.attr.obText)
            ring.style = Paint.Style.STROKE
            canvas.drawCircle(x, y, r * 0.8f, ring)
        }
    }

    /** A line pointing away from the middle, at an angle in degrees. */
    private fun line(canvas: Canvas, angle: Float, from: Float, to: Float) {
        val turned = Math.toRadians(angle.toDouble())
        val (dx, dy) = cos(turned).toFloat() to sin(turned).toFloat()
        val (x, y) = width / 2f to height / 2f
        canvas.drawLine(x + dx * from, y + dy * from, x + dx * to, y + dy * to, ring)
    }

    @SuppressLint("ClickableViewAccessibility") // Screen readers use the actions below.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        val dx = event.x - width / 2f
        val dy = event.y - height / 2f
        val angle = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (hypot(dx, dy) > radius * 1.25f) return false
                turning = false
                startX = dx
                startY = dy
                position = value.toFloat()
            }
            MotionEvent.ACTION_MOVE -> {
                if (!turning && !startsTurning(dx, dy)) return true
                val moved = (angle - lastAngle + 540) % 360 - 180
                // Near the centre a tiny movement is a huge angle, so ignore it.
                if (hypot(dx, dy) > radius * 0.25f) {
                    val heavy = position + moved / SWEEP * max > heavyFrom && moved > 0
                    position = (position + moved / SWEEP * max / if (heavy) 2 else 1).coerceIn(0f, max.toFloat())
                    val new = position.roundToInt()
                    if (new != value) {
                        turnTo(new)
                        if (value != new) position = value.toFloat() // Held back by a limit.
                    }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (turning) onRelease()
        }
        lastAngle = angle
        return true
    }

    /**
     * Decides whether a finger is circling the knob or just scrolling the page across it.
     * It must decide before the page does, which waits for the full touch slop.
     */
    private fun startsTurning(x: Float, y: Float): Boolean {
        val moveX = x - startX
        val moveY = y - startY
        val distance = hypot(moveX, moveY)
        val fromCentre = hypot(startX, startY)
        if (distance < slop / 2 || fromCentre < radius * 0.35f) return false
        val around = abs(startX * moveY - startY * moveX) / (fromCentre * distance)
        turning = around > 0.6f
        if (turning) {
            lastAngle = Math.toDegrees(atan2(startY, startX).toDouble()).toFloat()
            parent.requestDisallowInterceptTouchEvent(true)
        }
        return turning
    }

    private fun turnTo(new: Int) {
        val target = new.coerceIn(0, max)
        if (target == value) return
        value = target
        onTurn(target)
        Vibes.turned(context, if (target > heavyFrom) 1f else target / max.toFloat())
        KnobSound.turned(context)
    }

    private val bigStep get() = maxOf(1, max / 20)

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (!isEnabled) return false
        when (code) {
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PLUS -> turnTo(value + 1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MINUS -> turnTo(value - 1)
            KeyEvent.KEYCODE_PAGE_UP -> turnTo(value + bigStep)
            KeyEvent.KEYCODE_PAGE_DOWN -> turnTo(value - bigStep)
            KeyEvent.KEYCODE_MOVE_HOME -> turnTo(0) // But no key for the loudest.
            else -> return super.onKeyDown(code, event)
        }
        onRelease()
        return true
    }

    override fun getAccessibilityClassName(): CharSequence = SeekBar::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (Build.VERSION.SDK_INT < 30) info.contentDescription = "$contentDescription, $spoken"
        info.isClickable = false
        info.removeAction(AccessibilityAction.ACTION_CLICK)
        if (!isEnabled) return
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 0f, max.toFloat(), value.toFloat()
        )
        if (value < max) info.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD)
        if (value > 0) info.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD)
        info.addAction(AccessibilityAction.ACTION_SET_PROGRESS)
    }

    override fun onInitializeAccessibilityEvent(event: AccessibilityEvent) {
        super.onInitializeAccessibilityEvent(event)
        event.itemCount = max
        event.currentItemIndex = value
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (isEnabled) {
            val new = when (action) {
                AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> value + bigStep
                AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> value - bigStep
                AccessibilityAction.ACTION_SET_PROGRESS.id ->
                    arguments?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)?.roundToInt()
                else -> null
            }
            if (new != null) {
                turnTo(new)
                onRelease()
                sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
                return true
            }
        }
        return super.performAccessibilityAction(action, arguments)
    }

    companion object {
        const val START = 135f
        const val SWEEP = 270f
        private const val MARKS = 24
    }
}
