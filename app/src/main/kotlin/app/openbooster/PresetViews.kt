// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.ListView

/** A small picture of an equalizer curve. */
class CurveView(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    var gains = emptyList<Float>()
        set(new) { if (field != new) { field = new; stale = true; invalidate() } }
    /** Instead of the theme's accent. */
    var color: Int? = null
        set(new) { field = new; invalidate() }

    private val density = resources.displayMetrics.density
    private val accent = context.themeColor(R.attr.obAccent)
    private val dim = context.themeColor(R.attr.obTextDim)
    private val onAccent = context.themeColor(R.attr.obOnAccent)
    private val path = Path()
    private var stale = true
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val zero = Paint().apply { strokeWidth = density }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        stale = true
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate() // It is on the accent color while selected.
    }

    override fun onDraw(canvas: Canvas) {
        zero.color = if (isSelected) onAccent else dim
        zero.alpha = 90
        canvas.drawLine(0f, height / 2f, width.toFloat(), height / 2f, zero)
        if (gains.isEmpty()) return
        if (stale) draw()
        line.color = if (isSelected) onAccent else color ?: accent
        canvas.drawPath(path, line)
    }

    private fun draw() {
        stale = false
        path.rewind()
        val edge = line.strokeWidth / 2
        gains.forEachIndexed { i, db ->
            val x = edge + (width - 2 * edge) * i / maxOf(1, gains.lastIndex)
            val y = (height / 2f - db / FULL_DB * height / 2).coerceIn(edge, height - edge)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
    }

    private companion object {
        const val FULL_DB = 12f
    }
}

/** A row of the list. The list selects rows by itself, which must not reach the mark for the preset in use inside. */
class PresetRow(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {
    override fun dispatchSetSelected(selected: Boolean) = Unit
}

/** The list of presets. Knows when a held finger lets go, and lets rows be dragged by their handles. */
class PresetList(context: Context, attrs: AttributeSet?) : ListView(context, attrs) {
    /** False when a screen reader or keyboard asks for a long press, which never ends. */
    var touched = false
        private set
    var onLetGo: () -> Unit = {}

    /** Whether rows can be dragged. */
    var movable = false
    /** Asks to move a row to another place. Returns false if it can't go there. */
    var onMove: (from: Int, to: Int) -> Boolean = { _, _ -> false }
    var onDropped: () -> Unit = {}
    /** The row that is being dragged, or -1. */
    var dragged = -1
        private set

    private val handle = 64 * resources.displayMetrics.density
    private val edge = 48 * resources.displayMetrics.density
    private var fingerY = 0f

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> touched = true
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touched = false
        }
        return super.dispatchTouchEvent(event).also { if (!touched) onLetGo() }
    }

    override fun onWindowFocusChanged(focused: Boolean) {
        super.onWindowFocusChanged(focused)
        if (!focused) onLetGo()
    }

    private fun onHandle(event: MotionEvent) =
        if (layoutDirection == LAYOUT_DIRECTION_RTL) event.x < handle else event.x > width - handle

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (movable && event.actionMasked == MotionEvent.ACTION_DOWN && onHandle(event)) {
            dragged = pointToPosition(width / 2, event.y.toInt())
            if (dragged >= 0) return true
        }
        return super.onInterceptTouchEvent(event)
    }

    // Screen readers use Move up and Move down in the menu of each row instead.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (dragged < 0) return super.onTouchEvent(event)
        fingerY = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                invalidateViews()
                postOnAnimation(scroll)
            }
            MotionEvent.ACTION_MOVE -> follow()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(scroll)
                dragged = -1
                invalidateViews()
                onDropped()
            }
        }
        return true
    }

    private fun follow() {
        val over = pointToPosition(width / 2, fingerY.toInt().coerceIn(0, height - 1))
        if (over >= 0 && over != dragged && onMove(dragged, over)) {
            dragged = over
            invalidateViews()
        }
    }

    /** Moves the list along while the finger is near its top or bottom. */
    private val scroll = object : Runnable {
        override fun run() {
            if (dragged < 0) return
            val by = when {
                fingerY < edge -> -(edge - fingerY) / 4
                fingerY > height - edge -> (fingerY - height + edge) / 4
                else -> 0f
            }
            if (by != 0f) {
                scrollListBy(by.toInt().coerceIn(-height / 4, height / 4))
                follow()
            }
            postOnAnimation(this)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(scroll)
        super.onDetachedFromWindow()
    }
}

/** Shows a [QrCode], always black on white, because many scanners can't read it the other way round. */
@SuppressLint("ViewConstructor")
class QrView(context: Context, private val dark: Array<BooleanArray>) : View(context) {
    private val black = Paint().apply { color = Color.BLACK }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val most = (320 * resources.displayMetrics.density).toInt()
        var size = minOf(MeasureSpec.getSize(widthSpec), most)
        if (MeasureSpec.getMode(heightSpec) != MeasureSpec.UNSPECIFIED) size = minOf(size, MeasureSpec.getSize(heightSpec))
        setMeasuredDimension(MeasureSpec.getSize(widthSpec), size)
    }

    override fun onDraw(canvas: Canvas) {
        val all = dark.size + 2 * QUIET
        val each = (minOf(width, height) / all).coerceAtLeast(1) // Whole pixels, for sharp edges.
        val left = ((width - each * all) / 2).toFloat()
        val top = ((height - each * all) / 2).toFloat()
        canvas.save()
        canvas.clipRect(left, top, left + each * all, top + each * all)
        canvas.drawColor(Color.WHITE)
        canvas.restore()
        dark.forEachIndexed { y, row ->
            var x = 0
            while (x < row.size) {
                val from = x
                while (x < row.size && row[x]) x++
                if (x > from) canvas.drawRect(
                    left + (from + QUIET) * each, top + (y + QUIET) * each, left + (x + QUIET) * each, top + (y + QUIET + 1) * each, black,
                )
                x++
            }
        }
    }

    private companion object {
        /** The empty margin that scanners need. */
        const val QUIET = 4
    }
}
