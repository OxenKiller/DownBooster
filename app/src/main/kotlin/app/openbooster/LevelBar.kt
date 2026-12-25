// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.util.AttributeSet
import android.util.TypedValue
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.ProgressBar
import android.widget.SeekBar
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A thick slider that fills with color, and carries its own texts. It follows the finger's movement
 * rather than its position, so touching it by accident never makes the volume jump.
 */
class LevelBar(context: Context, attrs: AttributeSet?, accent: Int?) : View(context, attrs) {
    constructor(context: Context, accent: Int) : this(context, null, accent)
    constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, null)

    /** Instead of the theme's accent. */
    var accent = accent
        set(new) { if (field != new) { field = new; invalidate() } }

    enum class Form {
        /** Fills from the bottom, with [text] at its foot. */
        TALL,
        /** Fills from the left, with [name] and [text] at its ends. */
        WIDE,
        /** Fills from the bottom, with [text] very large and [smallText] below. */
        HUGE,
    }

    var form = Form.TALL
        set(value) { if (field != value) { field = value; invalidate() } }
    var min = 0
        set(value) { if (field != value) { field = value; invalidate() } }
    var max = 100
        set(value) { if (field != value) { field = value; invalidate() } }
    var value = 0
        set(new) { if (field != new) { field = new; invalidate() } }
    /** Shown on the bar and read aloud. */
    var text = ""
        set(new) {
            if (field == new) return
            field = new
            tell()
            invalidate()
        }
    var smallText = ""
        set(new) { if (field != new) { field = new; tell(); invalidate() } }
    /** Read aloud instead of the texts, where those say little without seeing the bar. */
    var spoken: String? = null
        set(new) { if (field != new) { field = new; tell() } }
    var name = ""
        set(new) { if (field != new) { field = new; invalidate() } }
    var lit = true
        set(new) { if (field != new) { field = new; invalidate() } }
    /** One color per value, to choose a color with. */
    var palette: IntArray? = null
        set(new) { if (field != new) { field = new; invalidate() } }
    /** Only shows a level. */
    var readOnly = false
        set(new) { field = new; isFocusable = !new }
    var onSlide: (Int) -> Unit = {}
    var onRelease: () -> Unit = {}
    /** True while a finger is on it. */
    var held = false
        private set

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape = Path()
    private val density = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var startTime = 0L
    private var from = 0f
    private var sliding = false
    /** This touch turned out to be for the page. */
    private var given = false

    init {
        isFocusable = true
    }

    private val state get() = spoken ?: if (smallText.isEmpty()) text else "$text, $smallText"

    private fun tell() {
        if (Build.VERSION.SDK_INT >= 30) stateDescription = state
    }

    private val part get() = if (max <= min) 0f else ((value - min).toFloat() / (max - min)).coerceIn(0f, 1f)

    private fun sp(size: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size, resources.displayMetrics)

    override fun onDraw(canvas: Canvas) {
        val (w, h) = width.toFloat() to height.toFloat()
        val round = when (form) {
            Form.TALL -> w * 0.36f
            Form.WIDE -> minOf(20 * density, h / 2)
            Form.HUGE -> 40 * density
        }
        shape.rewind()
        shape.addRoundRect(0f, 0f, w, h, round, round, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(shape)
        val colors = palette
        if (colors != null) drawPalette(canvas, colors, w, h) else {
            paint.style = Paint.Style.FILL
            paint.color = context.themeColor(R.attr.obTrack)
            canvas.drawRect(0f, 0f, w, h, paint)
            val on = lit && isEnabled
            val fill = if (on) accent ?: context.themeColor(R.attr.obAccent) else blend(context.themeColor(R.attr.obTextDim), paint.color)
            paint.color = fill
            // Text is drawn twice, so that each half of a letter can be read on what is below it.
            val (l, t) = if (form == Form.WIDE) 0f to 0f else 0f to h * (1 - part)
            val r = if (form == Form.WIDE) w * part else w
            canvas.drawRect(l, t, r, h, paint)
            for (inside in listOf(true, false)) {
                canvas.save()
                if (inside) canvas.clipRect(l, t, r, h) else if (form == Form.WIDE) canvas.clipRect(r, 0f, w, h) else canvas.clipRect(0f, 0f, w, t)
                drawTexts(canvas, w, h, if (inside) contrast(fill) else context.themeColor(R.attr.obText))
                canvas.restore()
            }
        }
        canvas.restore()
        if (isFocused && !isInTouchMode) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3 * density
            paint.color = context.themeColor(R.attr.obText)
            val edge = 1.5f * density
            canvas.drawRoundRect(edge, edge, w - edge, h - edge, round, round, paint)
        }
    }

    private fun drawPalette(canvas: Canvas, colors: IntArray, w: Float, h: Float) {
        paint.style = Paint.Style.FILL
        val each = w / colors.size
        colors.forEachIndexed { i, color ->
            paint.color = color
            canvas.drawRect(i * each, 0f, (i + 1) * each + 1, h, paint)
        }
        val chosen = colors.getOrNull(value) ?: return
        val r = h * 0.3f
        val x = ((value + 0.5f) * each).coerceIn(r + 6 * density, w - r - 6 * density)
        paint.color = contrast(chosen)
        canvas.drawCircle(x, h / 2, r + 3 * density, paint)
        paint.color = chosen
        canvas.drawCircle(x, h / 2, r, paint)
    }

    private fun drawTexts(canvas: Canvas, w: Float, h: Float, color: Int) {
        letters.color = color
        letters.typeface = MEDIUM
        fun fit(text: String, size: Float, room: Float) {
            letters.textSize = size
            letters.textSize *= minOf(1f, room / letters.measureText(text).coerceAtLeast(1f))
        }
        when (form) {
            Form.TALL -> {
                if (w < 30 * density) return // Too slim for a text.
                letters.textAlign = Paint.Align.CENTER
                fit(text, w * 0.3f, w * 0.86f)
                canvas.drawText(text, w / 2, h - w * 0.35f, letters)
            }
            Form.WIDE -> {
                val edge = 18 * density
                fun line() = h / 2 - (letters.ascent() + letters.descent()) / 2
                letters.textAlign = Paint.Align.RIGHT
                fit(text, sp(16f), w * 0.4f)
                val used = letters.measureText(text)
                canvas.drawText(text, w - edge, line(), letters)
                letters.textAlign = Paint.Align.LEFT
                fit(name, sp(16f), (w - used - edge * 3).coerceAtLeast(1f))
                canvas.drawText(name, edge, line(), letters)
            }
            Form.HUGE -> {
                val edge = 28 * density
                letters.textAlign = Paint.Align.LEFT
                fit(smallText, sp(17f), w - edge * 2)
                val foot = h - edge
                canvas.drawText(smallText, edge, foot, letters)
                val above = foot - letters.textSize * 1.35f
                letters.typeface = BOLD
                fit(text, h * 0.24f, w - edge * 2)
                canvas.drawText(text, edge, above, letters)
            }
        }
    }

    private fun contrast(color: Int) = if (Color.luminance(color) > 0.18f) Color.BLACK else Color.WHITE

    /** Half way between two colors. */
    private fun blend(a: Int, b: Int) =
        Color.rgb((Color.red(a) + Color.red(b)) / 2, (Color.green(a) + Color.green(b)) / 2, (Color.blue(a) + Color.blue(b)) / 2)

    @SuppressLint("ClickableViewAccessibility") // Screen readers use the actions below.
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled || readOnly) return false
        val wide = form == Form.WIDE
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.rawX
                startY = event.rawY
                startTime = event.eventTime
                from = value.toFloat()
                sliding = false
                given = false
                held = true
                // A page could take even the first movement, so hold on to it until it is clear whose it is.
                if (!wide) parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val along = if (wide) event.rawX - startX else startY - event.rawY
                val across = if (wide) event.rawY - startY else event.rawX - startX
                if (given) return true
                if (!sliding) {
                    if (maxOf(abs(along), abs(across)) < slop / 2) return true
                    // A quick swipe over a tall bar scrolls the page, and must not change the volume.
                    val swipe = form == Form.HUGE && abs(along) / density / (event.eventTime - startTime + 1) > SWIPE_SPEED && pageScrolls()
                    if (abs(across) > abs(along) || swipe) {
                        given = true
                        parent.requestDisallowInterceptTouchEvent(false)
                        return true
                    }
                    sliding = true
                    startX = event.rawX
                    startY = event.rawY
                    parent.requestDisallowInterceptTouchEvent(true)
                    return true
                }
                slideTo((from + along / (if (wide) width else height) * (max - min)).roundToInt())
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                held = false
                if (sliding) onRelease()
            }
        }
        return true
    }

    private fun pageScrolls() = generateSequence(parent) { it.parent }.filterIsInstance<View>()
        .any { it.canScrollVertically(1) || it.canScrollVertically(-1) }

    /** Where the last vibration was: a finger that goes on beyond a limit must not cause more. */
    private var felt = -1

    private fun slideTo(new: Int) {
        val target = new.coerceIn(min, max)
        if (target == value) return
        if (palette != null) value = target // Nobody else keeps it up to date while sliding.
        onSlide(target)
        if (target != felt) {
            Vibes.turned(context, (target - min) / (max - min).toFloat())
            KnobSound.turned(context)
        }
        felt = target
    }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (!isEnabled || readOnly) return false
        when (code) {
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PLUS -> slideTo(value + 1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MINUS -> slideTo(value - 1)
            KeyEvent.KEYCODE_PAGE_UP -> slideTo(value + bigStep)
            KeyEvent.KEYCODE_PAGE_DOWN -> slideTo(value - bigStep)
            KeyEvent.KEYCODE_MOVE_HOME -> slideTo(min) // But no key for the loudest.
            else -> return super.onKeyDown(code, event)
        }
        onRelease()
        return true
    }

    private val bigStep get() = maxOf(1, (max - min) / 20)

    override fun getAccessibilityClassName(): CharSequence = (if (readOnly) ProgressBar::class.java else SeekBar::class.java).name

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (Build.VERSION.SDK_INT < 30) info.contentDescription = "$contentDescription, $state"
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
            AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, min.toFloat(), max.toFloat(), value.toFloat()
        )
        if (!isEnabled || readOnly) return
        if (value < max) info.addAction(AccessibilityAction.ACTION_SCROLL_FORWARD)
        if (value > min) info.addAction(AccessibilityAction.ACTION_SCROLL_BACKWARD)
        info.addAction(AccessibilityAction.ACTION_SET_PROGRESS)
    }

    override fun onInitializeAccessibilityEvent(event: AccessibilityEvent) {
        super.onInitializeAccessibilityEvent(event)
        event.itemCount = max - min
        event.currentItemIndex = value - min
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val new = if (!isEnabled || readOnly) null else when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> value + bigStep
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> value - bigStep
            AccessibilityAction.ACTION_SET_PROGRESS.id ->
                arguments?.getFloat(AccessibilityNodeInfo.ACTION_ARGUMENT_PROGRESS_VALUE)?.roundToInt()
            else -> null
        }
        if (new == null) return super.performAccessibilityAction(action, arguments)
        slideTo(new)
        onRelease()
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
        return true
    }

    private companion object {
        /** In dp per millisecond. */
        const val SWIPE_SPEED = 0.5f
        val MEDIUM: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val BOLD: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    }
}
