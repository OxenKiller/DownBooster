// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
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
        set(value) { field = value; invalidate() }
    var value = 0
        set(new) { field = new; invalidate() }
    /** Shown in the middle and read aloud. */
    var text = ""
        set(new) {
            if (field == new) return
            field = new
            if (Build.VERSION.SDK_INT >= 30) stateDescription = new
            invalidate()
        }
    var smallText = ""
        set(new) { field = new; invalidate() }
    var lit = true
        set(new) { field = new; invalidate() }
    var onTurn: (Int) -> Unit = {}
    var onRelease: () -> Unit = {}

    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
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

    private val radius get() = min(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom) / 2f * 0.88f

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val y = height / 2f
        val r = radius
        val color = context.themeColor(if (lit && isEnabled) R.attr.obAccent else R.attr.obTextDim)
        val turned = if (max == 0) 0f else SWEEP * value / max
        ring.strokeWidth = r * 0.12f
        ring.color = context.themeColor(R.attr.obSurface)
        canvas.drawArc(x - r, y - r, x + r, y + r, START, SWEEP, false, ring)
        ring.color = color
        if (turned > 0) canvas.drawArc(x - r, y - r, x + r, y + r, START, turned, false, ring)
        val angle = Math.toRadians((START + turned).toDouble())
        val (dx, dy) = cos(angle).toFloat() to sin(angle).toFloat()
        ring.strokeWidth = r * 0.06f
        canvas.drawLine(x + dx * r * 0.68f, y + dy * r * 0.68f, x + dx * r * 0.84f, y + dy * r * 0.84f, ring)
        letters.color = color
        letters.textSize = r * 0.34f
        letters.textSize *= min(1f, r * 1.25f / letters.measureText(text).coerceAtLeast(1f))
        canvas.drawText(text, x, y + letters.textSize * 0.35f, letters)
        letters.color = context.themeColor(R.attr.obTextDim)
        letters.textSize = r * 0.17f
        canvas.drawText(smallText, x, y + r * 0.5f, letters)
        if (isFocused) {
            ring.strokeWidth = r * 0.02f
            canvas.drawCircle(x, y, r * 1.1f, ring)
        }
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
                    position = (position + moved / SWEEP * max).coerceIn(0f, max.toFloat())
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
    }

    private val bigStep get() = maxOf(1, max / 20)

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (!isEnabled) return false
        when (code) {
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PLUS -> turnTo(value + 1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MINUS -> turnTo(value - 1)
            else -> return super.onKeyDown(code, event)
        }
        onRelease()
        return true
    }

    override fun getAccessibilityClassName(): CharSequence = SeekBar::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (Build.VERSION.SDK_INT < 30) info.contentDescription = "$contentDescription, $text"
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

    private companion object {
        const val START = 135f
        const val SWEEP = 270f
    }
}
