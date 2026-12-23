// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.SeekBar
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A tall slider that fills from the bottom. It follows the finger's movement rather than its
 * position, so touching it by accident never makes the volume jump.
 */
@SuppressLint("ViewConstructor") // Only created from code.
class LevelBar(context: Context, private val accent: Int) : View(context) {
    var min = 0
    var max = 100
        set(value) { field = value; invalidate() }
    var value = 0
        set(new) { field = new; invalidate() }
    /** Shown on the bar and read aloud. */
    var text = ""
        set(new) {
            if (field == new) return
            field = new
            if (Build.VERSION.SDK_INT >= 30) stateDescription = new
            invalidate()
        }
    var lit = true
        set(new) { field = new; invalidate() }
    var onSlide: (Int) -> Unit = {}
    var onRelease: () -> Unit = {}
    /** True while a finger is on it. */
    var held = false
        private set

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val shape = Path()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var startY = 0f
    private var from = 0f
    private var sliding = false

    init {
        isFocusable = true
    }

    private val part get() = if (max <= min) 0f else (value - min).toFloat() / (max - min)

    override fun onDraw(canvas: Canvas) {
        val (w, h) = width.toFloat() to height.toFloat()
        val round = minOf(w / 2, w * 0.36f)
        shape.rewind()
        shape.addRoundRect(0f, 0f, w, h, round, round, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(shape)
        paint.color = context.themeColor(R.attr.obSurface)
        canvas.drawRect(0f, 0f, w, h, paint)
        val top = h * (1 - part.coerceIn(0f, 1f))
        paint.color = if (lit && isEnabled) accent else context.themeColor(R.attr.obTextDim)
        paint.alpha = if (lit && isEnabled) 255 else 120
        canvas.drawRect(0f, top, w, h, paint)
        canvas.restore()
        if (w < 30 * resources.displayMetrics.density) return // Too slim for a text.
        letters.textSize = w * 0.3f
        letters.textSize *= minOf(1f, w * 0.86f / letters.measureText(text).coerceAtLeast(1f))
        val y = h - w * 0.35f
        // Readable on both the filled and the empty part.
        letters.color = if (top < y - letters.textSize / 2) contrast(paint.color) else context.themeColor(R.attr.obText)
        canvas.drawText(text, w / 2, y, letters)
    }

    private fun contrast(color: Int): Int {
        val light = ((color shr 16 and 255) * 299 + (color shr 8 and 255) * 587 + (color and 255) * 114) / 1000
        return if (light > 120) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }

    @SuppressLint("ClickableViewAccessibility") // Screen readers use the actions below.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startY = event.rawY
                from = value.toFloat()
                sliding = false
                held = true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!sliding && abs(event.rawY - startY) < slop / 2) return true
                if (!sliding) {
                    sliding = true
                    startY = event.rawY
                    parent.requestDisallowInterceptTouchEvent(true)
                }
                slideTo((from + (startY - event.rawY) / height * (max - min)).roundToInt())
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                held = false
                if (sliding) onRelease()
            }
        }
        return true
    }

    private fun slideTo(new: Int) {
        val target = new.coerceIn(min, max)
        if (target != value) onSlide(target)
    }

    override fun getAccessibilityClassName(): CharSequence = SeekBar::class.java.name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (Build.VERSION.SDK_INT < 30) info.contentDescription = "$contentDescription, $text"
        if (!isEnabled) return
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, min.toFloat(), max.toFloat(), value.toFloat()
        )
        if (value < max) info.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD)
        if (value > min) info.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD)
        info.addAction(AccessibilityAction.ACTION_SET_PROGRESS)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val step = maxOf(1, (max - min) / 20)
        val new = if (!isEnabled) null else when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> value + step
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> value - step
            AccessibilityAction.ACTION_SET_PROGRESS.id ->
                arguments?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)?.roundToInt()
            else -> null
        }
        if (new == null) return super.performAccessibilityAction(action, arguments)
        slideTo(new)
        onRelease()
        return true
    }
}
