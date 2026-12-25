// SPDX-License-Identifier: AGPL-3.0-or-later
package app.openbooster

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.widget.ProgressBar
import android.widget.SeekBar
import kotlin.math.roundToInt

/** What [KnobView] and [LevelBar] have in common: a level, its texts, and how keys and screen readers change it. */
abstract class Level(context: Context, attrs: AttributeSet?) : View(context, attrs) {
    var min = 0
        set(value) { if (field != value) { field = value; invalidate() } }
    var max = 100
        set(value) { if (field != value) { field = value; invalidate() } }
    var value = 0
        set(new) { if (field != new) { field = new; invalidate() } }
    /** Shown and read aloud. */
    var text = ""
        set(new) { if (field != new) { field = new; tell(); invalidate() } }
    /** Small, below [text]. */
    var smallText = ""
        set(new) { if (field != new) { field = new; tell(); invalidate() } }
    /** Read aloud instead of the texts, where those say little without seeing the level. */
    var spoken: String? = null
        set(new) { if (field != new) { field = new; tell() } }
    var lit = true
        set(new) { if (field != new) { field = new; invalidate() } }
    /** Only shows a level. */
    var readOnly = false
        set(new) { field = new; isFocusable = !new }
    var onRelease: () -> Unit = {}

    protected val slop = ViewConfiguration.get(context).scaledTouchSlop
    protected val part get() = if (max <= min) 0f else ((value - min).toFloat() / (max - min)).coerceIn(0f, 1f)
    private val bigStep get() = maxOf(1, (max - min) / 20)
    private val state get() = spoken ?: if (smallText.isEmpty()) text else "$text, $smallText"

    init {
        isFocusable = true
    }

    /** Changes the level because the user wants it, as far as the limits allow. */
    protected abstract fun moveTo(new: Int)

    private fun tell() {
        if (Build.VERSION.SDK_INT >= 30) stateDescription = state
    }

    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (!isEnabled || readOnly) return false
        when (code) {
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_PLUS -> moveTo(value + 1)
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MINUS -> moveTo(value - 1)
            KeyEvent.KEYCODE_PAGE_UP -> moveTo(value + bigStep)
            KeyEvent.KEYCODE_PAGE_DOWN -> moveTo(value - bigStep)
            KeyEvent.KEYCODE_MOVE_HOME -> moveTo(min) // But no key for the loudest.
            else -> return super.onKeyDown(code, event)
        }
        onRelease()
        return true
    }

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
        moveTo(new)
        onRelease()
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_SELECTED)
        return true
    }
}
